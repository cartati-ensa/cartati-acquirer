package com.cartati.merchant.transaction;

import com.cartati.merchant.metrics.PaymentMetrics;
import com.cartati.merchant.client.SwitchClient;
import com.cartati.merchant.client.dto.SwitchResponse;
import com.cartati.merchant.transaction.dto.CreateTransactionRequest;
import com.cartati.merchant.transaction.dto.TransactionResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.web.client.ResourceAccessException;
import com.cartati.merchant.client.dto.SwitchRequest;
import org.mockito.ArgumentCaptor;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TransactionServiceTest {

    private static final String MASKED = "411111******1111";

    @Mock TransactionRepository repository;
    @Mock SwitchClient switchClient;
    @Mock PaymentMetrics metrics;
    @InjectMocks TransactionService service;

    /**
     * CFL-48 : l'application d'une décision relit la transaction via findById et persiste via saveAndFlush
     * (possiblement 2 fois : insertion initiale puis application). On relie ces deux accès sur un petit
     * magasin en mémoire (stubs lenient : inoffensifs pour les tests qui ne déclenchent pas l'application).
     */
    @BeforeEach
    void linkRepositoryReads() {
        Map<String, Transaction> store = new ConcurrentHashMap<>();
        lenient().when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(inv -> {
            Transaction saved = inv.getArgument(0);
            store.put(saved.getTransactionId(), saved);
            return saved;
        });
        lenient().when(repository.findById(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(store.get(inv.getArgument(0, String.class))));
    }

    private CreateTransactionRequest request() {
        return request(1500, "4111111111111111");
    }

    private CreateTransactionRequest request(long amount, String card) {
        return new CreateTransactionRequest("M1", "CMD-001", amount, "MAD", card, 12, 2030, "123");
    }

    /** Construit un SwitchResponse AUTORISEE minimal. */
    private SwitchResponse autorisee(String txId) {
        return new SwitchResponse(txId, "AUTORISEE", null, "AUTH-001", false, null, null, MASKED, 1500L, "MAD", Instant.now());
    }

    /** Construit un SwitchResponse REFUSEE avec declineCode. */
    private SwitchResponse refusee(String txId, String declineCode) {
        return new SwitchResponse(txId, "REFUSEE", declineCode, null, false, null, null, MASKED, 1500L, "MAD", Instant.now());
    }

    @Test
    void create_nouvelle_transaction_en_attente_avec_id_et_pan_masque() {
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001"))
            .thenReturn(Optional.empty());
        when(switchClient.authorize(any()))
            .thenAnswer(inv -> autorisee(inv.getArgument(0, com.cartati.merchant.client.dto.SwitchRequest.class).transactionId()));

        TransactionResponse response = service.create(request());

        assertThat(response.transactionId()).isNotBlank();
        assertThat(response.amountCents()).isEqualTo(1500L);
        assertThat(response.maskedPan()).isEqualTo(MASKED);
        assertThat(response.maskedPan()).doesNotContain("4111111111111111");
        // CFL-48 : insertion initiale puis application de la décision (relecture) => 2 persistances
        verify(repository, times(2)).saveAndFlush(any(Transaction.class));
        verify(metrics).recordPaymentCreated();
        verify(metrics).recordStatusTransition(TransactionStatus.EN_ATTENTE, TransactionStatus.AUTORISEE);
    }

    @Test
    void create_meme_demande_deux_fois_ne_cree_qu_une_transaction() {
        Transaction existante = new Transaction("M1", "CMD-001", com.cartati.merchant.money.Money.fromCents(1500), "MAD", MASKED);
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001"))
            .thenReturn(Optional.of(existante));

        TransactionResponse response = service.create(request());

        assertThat(response.transactionId()).isEqualTo(existante.getTransactionId());
        verify(repository, never()).saveAndFlush(any());
        verify(metrics, never()).recordPaymentCreated();
    }

    @Test
    void meme_commande_avec_un_montant_different_est_un_conflit() {
        Transaction existante = new Transaction("M1", "CMD-001", com.cartati.merchant.money.Money.fromCents(1500), "MAD", MASKED);
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001"))
            .thenReturn(Optional.of(existante));

        assertThatThrownBy(() -> service.create(request(9900, "4111111111111111")))
            .isInstanceOf(IdempotencyConflictException.class);
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void meme_commande_avec_une_autre_carte_est_un_conflit() {
        Transaction existante = new Transaction("M1", "CMD-001", com.cartati.merchant.money.Money.fromCents(1500), "MAD", MASKED);
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001"))
            .thenReturn(Optional.of(existante));

        assertThatThrownBy(() -> service.create(request(1500, "5500000000000004")))
            .isInstanceOf(IdempotencyConflictException.class);
    }

    @Test
    void deux_demandes_simultanees_renvoient_la_transaction_gagnante() {
        Transaction gagnante = new Transaction("M1", "CMD-001", com.cartati.merchant.money.Money.fromCents(1500), "MAD", MASKED);
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001"))
            .thenReturn(Optional.empty())
            .thenReturn(Optional.of(gagnante));
        when(repository.saveAndFlush(any(Transaction.class)))
            .thenThrow(new DataIntegrityViolationException("uk merchant_id/order_reference"));

        TransactionResponse response = service.create(request());

        assertThat(response.transactionId()).isEqualTo(gagnante.getTransactionId());
        verify(metrics, never()).recordPaymentCreated();
    }

    @Test
    void le_pan_est_masque_au_format_des_contrats_6_plus_4() {
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001"))
            .thenReturn(Optional.empty());
        when(switchClient.authorize(any()))
            .thenAnswer(inv -> autorisee(inv.getArgument(0, com.cartati.merchant.client.dto.SwitchRequest.class).transactionId()));

        assertThat(service.create(request(1500, "4111 1111 1111 1111")).maskedPan()).isEqualTo(MASKED);
    }

    @Test
    void les_identifiants_generes_sont_uniques() {
        Transaction a = new Transaction("M1", "A", com.cartati.merchant.money.Money.fromCents(100), "MAD", MASKED);
        Transaction b = new Transaction("M1", "B", com.cartati.merchant.money.Money.fromCents(100), "MAD", MASKED);

        assertThat(a.getTransactionId()).isNotEqualTo(b.getTransactionId());
    }

    @Test
    void create_switch_repond_autorisee_met_a_jour_le_statut() {
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001"))
            .thenReturn(Optional.empty());
        when(switchClient.authorize(any()))
            .thenAnswer(inv -> autorisee(inv.getArgument(0, com.cartati.merchant.client.dto.SwitchRequest.class).transactionId()));

        TransactionResponse response = service.create(request());

        assertThat(response.status()).isEqualTo(TransactionStatus.AUTORISEE);
        assertThat(response.refusalCode()).isNull();
    }

    @Test
    void create_switch_repond_refusee_met_a_jour_le_statut_et_le_code_refus() {
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001"))
            .thenReturn(Optional.empty());
        when(switchClient.authorize(any()))
            .thenAnswer(inv -> refusee(inv.getArgument(0, com.cartati.merchant.client.dto.SwitchRequest.class).transactionId(), "SOLDE_INSUFFISANT"));

        TransactionResponse response = service.create(request());

        assertThat(response.status()).isEqualTo(TransactionStatus.REFUSEE);
        assertThat(response.refusalCode()).isEqualTo("SOLDE_INSUFFISANT");
    }

    @Test
    void create_switch_timeout_leve_SwitchCallException_et_statut_reste_EN_ATTENTE() {
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001"))
            .thenReturn(Optional.empty());
        when(switchClient.authorize(any()))
            .thenThrow(new ResourceAccessException("timeout"));

        assertThatThrownBy(() -> service.create(request()))
            .isInstanceOf(SwitchCallException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void create_switch_erreur_reseau_leve_SwitchCallException() {
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001"))
            .thenReturn(Optional.empty());
        when(switchClient.authorize(any()))
            .thenThrow(new ResourceAccessException("connection refused"));

        assertThatThrownBy(() -> service.create(request()))
            .isInstanceOf(SwitchCallException.class)
            .hasMessageContaining("Switch injoignable");
    }

    /** SwitchResponse EN_ATTENTE avec OTP demandé. */
    private SwitchResponse otpDemande(String txId) {
        return new SwitchResponse(txId, "EN_ATTENTE", null, null, true, Instant.now().plusSeconds(300),
                "OTP incorrect, 2 essai(s) restant(s)", MASKED, 1500L, "MAD", Instant.now());
    }

    @Test
    void la_date_d_expiration_et_le_cvv_sont_transmis_au_switch() {
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001")).thenReturn(Optional.empty());
        when(switchClient.authorize(any()))
            .thenAnswer(inv -> autorisee(inv.getArgument(0, SwitchRequest.class).transactionId()));

        service.create(request());

        ArgumentCaptor<SwitchRequest> sent = ArgumentCaptor.forClass(SwitchRequest.class);
        verify(switchClient).authorize(sent.capture());
        assertThat(sent.getValue().card().expiryMonth()).isEqualTo(12);
        assertThat(sent.getValue().card().expiryYear()).isEqualTo(2030);
        assertThat(sent.getValue().card().cvv()).isEqualTo("123");
    }

    @Test
    void reponse_autorisee_conserve_le_code_d_autorisation() {
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001")).thenReturn(Optional.empty());
        when(switchClient.authorize(any()))
            .thenAnswer(inv -> autorisee(inv.getArgument(0, SwitchRequest.class).transactionId()));

        TransactionResponse response = service.create(request());

        assertThat(response.authorizationCode()).isEqualTo("AUTH-001");
        assertThat(response.otpRequired()).isFalse();
    }

    @Test
    void otp_demande_laisse_la_transaction_en_attente_sans_erreur() {
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001")).thenReturn(Optional.empty());
        when(switchClient.authorize(any()))
            .thenAnswer(inv -> otpDemande(inv.getArgument(0, SwitchRequest.class).transactionId()));

        TransactionResponse response = service.create(request());

        assertThat(response.status()).isEqualTo(TransactionStatus.EN_ATTENTE);
        assertThat(response.otpRequired()).isTrue();
        assertThat(response.authorizationCode()).isNull();
    }

    @Test
    void reponse_switch_pour_une_autre_transaction_est_ignoree() {
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001")).thenReturn(Optional.empty());
        when(switchClient.authorize(any())).thenReturn(autorisee("autre-id"));

        TransactionResponse response = service.create(request());

        assertThat(response.status()).isEqualTo(TransactionStatus.EN_ATTENTE);
        verify(repository, never()).save(any());
    }

    @Test
    void submitOtp_valide_autorise_la_transaction() {
        Transaction t = new Transaction("M1", "CMD-001", com.cartati.merchant.money.Money.fromCents(1500), "MAD", MASKED);
        t.applyDecision(TransactionStatus.EN_ATTENTE, null, true, null);
        when(repository.findById(t.getTransactionId())).thenReturn(Optional.of(t));
        when(switchClient.submitOtp(t.getTransactionId(), "482913")).thenReturn(autorisee(t.getTransactionId()));

        TransactionResponse response = service.submitOtp(t.getTransactionId(), "482913");

        assertThat(response.status()).isEqualTo(TransactionStatus.AUTORISEE);
        assertThat(response.otpRequired()).isFalse();
    }

    @Test
    void submitOtp_invalide_refuse_avec_OTP_INVALIDE() {
        Transaction t = new Transaction("M1", "CMD-001", com.cartati.merchant.money.Money.fromCents(1500), "MAD", MASKED);
        t.applyDecision(TransactionStatus.EN_ATTENTE, null, true, null);
        when(repository.findById(t.getTransactionId())).thenReturn(Optional.of(t));
        when(switchClient.submitOtp(t.getTransactionId(), "000000"))
            .thenReturn(refusee(t.getTransactionId(), "OTP_INVALIDE"));

        TransactionResponse response = service.submitOtp(t.getTransactionId(), "000000");

        assertThat(response.status()).isEqualTo(TransactionStatus.REFUSEE);
        assertThat(response.refusalCode()).isEqualTo("OTP_INVALIDE");
    }

    @Test
    void submitOtp_sans_otp_attendu_est_un_conflit() {
        Transaction t = new Transaction("M1", "CMD-001", com.cartati.merchant.money.Money.fromCents(1500), "MAD", MASKED);
        when(repository.findById(t.getTransactionId())).thenReturn(Optional.of(t));

        assertThatThrownBy(() -> service.submitOtp(t.getTransactionId(), "482913"))
            .isInstanceOf(InvalidTransactionStateException.class);
        verifyNoInteractions(switchClient);
    }

    @Test
    void findById_inconnu_leve_TransactionNotFoundException() {
        when(repository.findById("inconnu")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.findById("inconnu"))
            .isInstanceOf(TransactionNotFoundException.class);
    }

    @Test
    void reponse_switch_avec_un_autre_montant_est_ignoree() {
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001")).thenReturn(Optional.empty());
        when(switchClient.authorize(any())).thenAnswer(inv -> new SwitchResponse(
            inv.getArgument(0, com.cartati.merchant.client.dto.SwitchRequest.class).transactionId(),
            "AUTORISEE", null, "AUTH-001", false, null, null, MASKED, 150000L, "MAD", Instant.now()));

        TransactionResponse response = service.create(request());

        assertThat(response.status()).isEqualTo(TransactionStatus.EN_ATTENTE);
        assertThat(response.amountCents()).isEqualTo(1500L);
    }

    @Test
    void montant_stocke_en_bigdecimal_et_envoye_en_centimes() {
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001")).thenReturn(Optional.empty());
        when(switchClient.authorize(any()))
            .thenAnswer(inv -> autorisee(inv.getArgument(0, com.cartati.merchant.client.dto.SwitchRequest.class).transactionId()));

        service.create(request());

        org.mockito.ArgumentCaptor<Transaction> saved = org.mockito.ArgumentCaptor.forClass(Transaction.class);
        org.mockito.Mockito.verify(repository, atLeastOnce()).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getAmount()).isEqualByComparingTo("15.00");
        org.mockito.ArgumentCaptor<com.cartati.merchant.client.dto.SwitchRequest> sent =
            org.mockito.ArgumentCaptor.forClass(com.cartati.merchant.client.dto.SwitchRequest.class);
        org.mockito.Mockito.verify(switchClient).authorize(sent.capture());
        assertThat(sent.getValue().amount()).isEqualTo(1500L);
    }

    // --- Lecture d'état : transaction inconnue de l'émetteur (404 relayé par le switch) ---

    private Transaction enAttenteAvecOtp() {
        Transaction t = new Transaction("M1", "CMD-404", com.cartati.merchant.money.Money.fromCents(1500), "MAD", MASKED);
        t.applyDecision(TransactionStatus.EN_ATTENTE, null, true, null);
        when(repository.findById(t.getTransactionId())).thenReturn(Optional.of(t));
        when(switchClient.getState(t.getTransactionId())).thenThrow(
                org.springframework.web.client.HttpClientErrorException.create(
                        org.springframework.http.HttpStatus.NOT_FOUND, "Not Found",
                        org.springframework.http.HttpHeaders.EMPTY, new byte[0], null));
        return t;
    }

    @Test
    void getState_inconnue_de_l_emetteur_juste_apres_creation_reste_EN_ATTENTE() {
        Transaction t = enAttenteAvecOtp();
        service.setClock(java.time.Clock.fixed(t.getCreatedAt().plusSeconds(5), java.time.ZoneOffset.UTC));

        TransactionResponse response = service.getState(t.getTransactionId());

        assertThat(response.status()).isEqualTo(TransactionStatus.EN_ATTENTE);
    }

    @Test
    void getState_inconnue_de_l_emetteur_apres_le_delai_est_REFUSEE_BANQUE_INDISPONIBLE() {
        Transaction t = enAttenteAvecOtp();
        service.setClock(java.time.Clock.fixed(
                t.getCreatedAt().plus(TransactionService.UNKNOWN_AT_ISSUER_GRACE).plusSeconds(1), java.time.ZoneOffset.UTC));

        TransactionResponse response = service.getState(t.getTransactionId());

        assertThat(response.status()).isEqualTo(TransactionStatus.REFUSEE);
        assertThat(response.refusalCode()).isEqualTo("BANQUE_INDISPONIBLE");
        assertThat(response.otpRequired()).isFalse();
    }

    @Test
    void getState_switch_injoignable_reste_EN_ATTENTE_meme_apres_le_delai() {
        Transaction t = new Transaction("M1", "CMD-503", com.cartati.merchant.money.Money.fromCents(1500), "MAD", MASKED);
        t.applyDecision(TransactionStatus.EN_ATTENTE, null, true, null);
        when(repository.findById(t.getTransactionId())).thenReturn(Optional.of(t));
        when(switchClient.getState(t.getTransactionId())).thenThrow(
                new org.springframework.web.client.ResourceAccessException("timeout"));
        service.setClock(java.time.Clock.fixed(t.getCreatedAt().plusSeconds(3600), java.time.ZoneOffset.UTC));

        TransactionResponse response = service.getState(t.getTransactionId());

        assertThat(response.status()).isEqualTo(TransactionStatus.EN_ATTENTE);
    }

    // --- CFL-70 : capture ---

    private Transaction autorisee() {
        Transaction t = new Transaction("M1", "CMD-CAP", com.cartati.merchant.money.Money.fromCents(1500), "MAD", MASKED);
        t.applyDecision(TransactionStatus.AUTORISEE, null, false, "AUTH-001");
        when(repository.findById(t.getTransactionId())).thenReturn(Optional.of(t));
        return t;
    }

    private SwitchResponse capturee(String txId) {
        return new SwitchResponse(txId, "CAPTUREE", null, null, false, null, null, MASKED, 1500L, "MAD", Instant.now());
    }

    @Test
    void capture_totale_passe_en_CAPTUREE_et_garde_le_code_d_autorisation() {
        Transaction t = autorisee();
        when(switchClient.capture(t.getTransactionId(), 1500L)).thenReturn(capturee(t.getTransactionId()));

        TransactionResponse response = service.capture(t.getTransactionId(), null);

        assertThat(response.status()).isEqualTo(TransactionStatus.CAPTUREE);
        assertThat(response.authorizationCode()).isEqualTo("AUTH-001");
        assertThat(t.getCapturedAmount()).isEqualByComparingTo("15.00");
    }

    @Test
    void capture_partielle_envoie_le_montant_demande() {
        Transaction t = autorisee();
        when(switchClient.capture(t.getTransactionId(), 1000L)).thenReturn(capturee(t.getTransactionId()));

        service.capture(t.getTransactionId(), 1000L);

        verify(switchClient).capture(t.getTransactionId(), 1000L);
        assertThat(t.getCapturedAmount()).isEqualByComparingTo("10.00");
    }

    @Test
    void capture_deja_faite_ne_rappelle_pas_le_switch() {
        Transaction t = autorisee();
        t.markCaptured(com.cartati.merchant.money.Money.fromCents(1500));

        TransactionResponse response = service.capture(t.getTransactionId(), null);

        assertThat(response.status()).isEqualTo(TransactionStatus.CAPTUREE);
        verify(switchClient, never()).capture(anyString(), anyLong());
    }

    @Test
    void capture_d_une_transaction_non_autorisee_est_un_conflit() {
        Transaction t = new Transaction("M1", "CMD-REF", com.cartati.merchant.money.Money.fromCents(1500), "MAD", MASKED);
        t.applyDecision(TransactionStatus.REFUSEE, "SOLDE_INSUFFISANT", false, null);
        when(repository.findById(t.getTransactionId())).thenReturn(Optional.of(t));

        assertThatThrownBy(() -> service.capture(t.getTransactionId(), null))
                .isInstanceOf(InvalidTransactionStateException.class);
        verify(switchClient, never()).capture(anyString(), anyLong());
    }

    @Test
    void capture_superieure_au_montant_autorise_est_refusee() {
        Transaction t = autorisee();

        assertThatThrownBy(() -> service.capture(t.getTransactionId(), 1501L))
                .isInstanceOf(InvalidCaptureAmountException.class);
        assertThatThrownBy(() -> service.capture(t.getTransactionId(), 0L))
                .isInstanceOf(InvalidCaptureAmountException.class);
        verify(switchClient, never()).capture(anyString(), anyLong());
    }

    @Test
    void capture_switch_injoignable_la_transaction_reste_AUTORISEE() {
        Transaction t = autorisee();
        when(switchClient.capture(t.getTransactionId(), 1500L))
                .thenThrow(new org.springframework.web.client.ResourceAccessException("timeout"));

        assertThatThrownBy(() -> service.capture(t.getTransactionId(), null))
                .isInstanceOf(SwitchCallException.class);
        assertThat(t.getStatus()).isEqualTo(TransactionStatus.AUTORISEE);
        assertThat(t.getCapturedAmount()).isNull();
    }

    @Test
    void capture_refusee_par_la_banque_409_est_un_conflit_et_reste_AUTORISEE() {
        Transaction t = autorisee();
        when(switchClient.capture(t.getTransactionId(), 1500L)).thenThrow(
                org.springframework.web.client.HttpClientErrorException.create(
                        org.springframework.http.HttpStatus.CONFLICT, "Conflict",
                        org.springframework.http.HttpHeaders.EMPTY, new byte[0], null));

        assertThatThrownBy(() -> service.capture(t.getTransactionId(), null))
                .isInstanceOf(InvalidTransactionStateException.class);
        assertThat(t.getStatus()).isEqualTo(TransactionStatus.AUTORISEE);
    }

    @Test
    void submitOtp_deja_decide_par_la_banque_renvoie_l_etat_reel_et_non_injoignable() {
        Transaction t = new Transaction("M1", "CMD-409", com.cartati.merchant.money.Money.fromCents(1500), "MAD", MASKED);
        t.applyDecision(TransactionStatus.EN_ATTENTE, null, true, null);
        when(repository.findById(t.getTransactionId())).thenReturn(Optional.of(t));
        when(switchClient.submitOtp(t.getTransactionId(), "482913")).thenThrow(
                org.springframework.web.client.HttpClientErrorException.create(
                        org.springframework.http.HttpStatus.CONFLICT, "Conflict",
                        org.springframework.http.HttpHeaders.EMPTY, new byte[0], null));
        when(switchClient.getState(t.getTransactionId())).thenReturn(autorisee(t.getTransactionId()));

        assertThat(service.submitOtp(t.getTransactionId(), "482913").status()).isEqualTo(TransactionStatus.AUTORISEE);
    }
}
