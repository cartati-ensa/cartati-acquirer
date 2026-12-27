package com.cartati.merchant.space;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cartati.merchant.client.CancelReason;
import com.cartati.merchant.client.SwitchClient;
import com.cartati.merchant.client.dto.SwitchRefundResponse;
import com.cartati.merchant.client.dto.SwitchResponse;
import com.cartati.merchant.money.Money;
import com.cartati.merchant.transaction.Transaction;
import com.cartati.merchant.transaction.TransactionRepository;
import com.cartati.merchant.transaction.TransactionService;
import com.cartati.merchant.transaction.TransactionStatus;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

/** CFL-58 : annulation, remboursement, et annulation automatique quand le switch ne répond pas. */
@SpringBootTest
@AutoConfigureMockMvc
class CancelRefundTest {

    @Autowired MockMvc mockMvc;
    @Autowired TransactionRepository transactions;
    @Autowired MerchantUserRepository merchantUsers;
    @Autowired TransactionService service;
    @Autowired MeterRegistry meterRegistry;
    @MockBean SwitchClient switchClient;

    private final UUID merchantUser = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        transactions.deleteAll();
        merchantUsers.deleteAll();
        merchantUsers.save(new MerchantUser(merchantUser, "M-0001"));
    }

    private Transaction newTransaction(String merchantId) {
        return new Transaction(merchantId, "CMD-" + UUID.randomUUID(), Money.fromCents(10000), "MAD", "400000******1396");
    }

    private String authorized(String merchantId) {
        Transaction t = newTransaction(merchantId);
        t.applyDecision(TransactionStatus.AUTORISEE, null, false, "AUTH-1");
        return transactions.save(t).getTransactionId();
    }

    private String captured() {
        Transaction t = newTransaction("M-0001");
        t.applyDecision(TransactionStatus.AUTORISEE, null, false, "AUTH-1");
        t.markCaptured(Money.fromCents(8000)); // capture partielle : c'est elle qui borne les remboursements
        return transactions.save(t).getTransactionId();
    }

    private String unanswered(int ageSeconds) {
        Transaction t = newTransaction("M-0001");
        ReflectionTestUtils.setField(t, "createdAt", Instant.now().minusSeconds(ageSeconds));
        return transactions.save(t).getTransactionId();
    }

    private Transaction reload(String id) {
        return transactions.findById(id).orElseThrow();
    }

    private static SwitchResponse state(String id, String status, boolean otp) {
        return new SwitchResponse(id, status, null, null, otp, null, null, "400000******1396", 10000L, "MAD", Instant.now());
    }

    private static SwitchRefundResponse accepted(String id, UUID refundId, long amount, long total) {
        return new SwitchRefundResponse(id, refundId.toString(), "ACCEPTE", null, amount,
                total == 8000 ? "REMBOURSEE" : "CAPTUREE", total, Instant.now());
    }

    private static HttpClientErrorException http(HttpStatus status) {
        return HttpClientErrorException.create(status, status.name(), HttpHeaders.EMPTY, new byte[0], null);
    }

    private ResultActions cancel(String id) throws Exception {
        return mockMvc.perform(post("/api/transactions/" + id + "/cancel")
                .header("X-User-Id", merchantUser).header("X-User-Role", "MERCHANT"));
    }

    private ResultActions refund(String id, UUID refundId, long cents) throws Exception {
        return mockMvc.perform(post("/api/transactions/" + id + "/refunds")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refundId\":\"" + refundId + "\",\"amountCents\":" + cents + "}")
                .header("X-User-Id", merchantUser).header("X-User-Role", "MERCHANT"));
    }

    // --- Annulation par le commerçant ---

    @Test
    void annulation_avant_capture_puis_rejeu_sans_nouvel_appel() throws Exception {
        String id = authorized("M-0001");
        double transitionsBefore = meterRegistry.counter("cartati.payment.status.transitions",
                "status", "ANNULEE").count();
        when(switchClient.cancel(id, CancelReason.MERCHANT_CANCEL)).thenReturn(state(id, "ANNULEE", false));

        cancel(id).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ANNULEE"));
        cancel(id).andExpect(status().isOk());

        verify(switchClient, times(1)).cancel(id, CancelReason.MERCHANT_CANCEL);
        assertThat(meterRegistry.counter("cartati.payment.status.transitions",
                "status", "ANNULEE").count() - transitionsBefore).isEqualTo(1);
    }

    @Test
    void annulation_apres_capture_409_sans_appel() throws Exception {
        cancel(captured()).andExpect(status().isConflict());
        verify(switchClient, never()).cancel(anyString(), any());
    }

    @Test
    void annulation_409_relit_l_etat_deja_annulee_n_est_pas_une_erreur() throws Exception {
        String id = authorized("M-0001");
        when(switchClient.cancel(id, CancelReason.MERCHANT_CANCEL)).thenThrow(http(HttpStatus.CONFLICT));
        when(switchClient.getState(id)).thenReturn(state(id, "ANNULEE", false));

        cancel(id).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ANNULEE"));
    }

    @Test
    void annulation_409_deja_capturee_reste_une_erreur_et_la_capture_reste_relancable() throws Exception {
        String id = authorized("M-0001");
        when(switchClient.cancel(id, CancelReason.MERCHANT_CANCEL)).thenThrow(http(HttpStatus.CONFLICT));
        when(switchClient.getState(id)).thenReturn(state(id, "CAPTUREE", false));

        cancel(id).andExpect(status().isConflict());
        assertThat(reload(id).getStatus()).isEqualTo(TransactionStatus.AUTORISEE);
    }

    @Test
    void annulation_switch_injoignable_503_etat_inchange() throws Exception {
        String id = authorized("M-0001");
        when(switchClient.cancel(id, CancelReason.MERCHANT_CANCEL)).thenThrow(new ResourceAccessException("timeout"));

        cancel(id).andExpect(status().isServiceUnavailable());
        assertThat(reload(id).getStatus()).isEqualTo(TransactionStatus.AUTORISEE);
    }

    @Test
    void transaction_d_un_autre_commercant_404() throws Exception {
        String other = authorized("M-0002");
        cancel(other).andExpect(status().isNotFound());
        refund(other, UUID.randomUUID(), 100).andExpect(status().isNotFound());
        verify(switchClient, never()).cancel(anyString(), any());
        verify(switchClient, never()).refund(anyString(), anyString(), anyLong());
    }

    @Test
    void sans_identite_401() throws Exception {
        String id = authorized("M-0001");
        mockMvc.perform(post("/api/transactions/" + id + "/cancel")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/transactions/" + id + "/refunds").contentType(MediaType.APPLICATION_JSON)
                .content("{\"refundId\":\"" + UUID.randomUUID() + "\",\"amountCents\":1}")).andExpect(status().isUnauthorized());
    }

    // --- Remboursement ---

    @Test
    void remboursements_partiels_jusqu_au_montant_capture() throws Exception {
        String id = captured();
        double transitionsBefore = meterRegistry.counter("cartati.payment.status.transitions",
                "status", "REMBOURSEE").count();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        when(switchClient.refund(id, first.toString(), 5000)).thenReturn(accepted(id, first, 5000, 5000));
        when(switchClient.refund(id, second.toString(), 3000)).thenReturn(accepted(id, second, 3000, 8000));

        refund(id, first, 5000).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CAPTUREE"))
                .andExpect(jsonPath("$.capturedAmountCents").value(8000))
                .andExpect(jsonPath("$.refundedAmountCents").value(5000));
        refund(id, UUID.randomUUID(), 3001).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REFUND_AMOUNT"));
        refund(id, second, 3000).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REMBOURSEE"))
                .andExpect(jsonPath("$.refundedAmountCents").value(8000));
        // Réponse perdue côté écran : le même refundId renvoyé ne rappelle pas la banque
        refund(id, second, 3000).andExpect(status().isOk());
        verify(switchClient, times(1)).refund(id, second.toString(), 3000);
        assertThat(meterRegistry.counter("cartati.payment.status.transitions",
                "status", "REMBOURSEE").count() - transitionsBefore).isEqualTo(1);
    }

    @Test
    void remboursement_avant_capture_409_et_montant_nul_400() throws Exception {
        refund(authorized("M-0001"), UUID.randomUUID(), 100).andExpect(status().isConflict());
        refund(captured(), UUID.randomUUID(), 0).andExpect(status().isBadRequest());
        verify(switchClient, never()).refund(anyString(), anyString(), anyLong());
    }

    @Test
    void sans_reponse_le_remboursement_reste_en_cours_et_seul_le_meme_peut_etre_renvoye() throws Exception {
        String id = captured();
        UUID refundId = UUID.randomUUID();
        when(switchClient.refund(id, refundId.toString(), 5000))
                .thenThrow(new ResourceAccessException("timeout"))
                .thenReturn(accepted(id, refundId, 5000, 5000));

        refund(id, refundId, 5000).andExpect(status().isServiceUnavailable());
        assertThat(reload(id).getPendingRefundId()).isEqualTo(refundId.toString());
        refund(id, UUID.randomUUID(), 5000).andExpect(status().isConflict());

        refund(id, refundId, 5000).andExpect(status().isOk())
                .andExpect(jsonPath("$.refundedAmountCents").value(5000))
                .andExpect(jsonPath("$.pendingRefundId").isEmpty());
        verify(switchClient, times(2)).refund(eq(id), anyString(), anyLong());
    }

    @Test
    void refus_de_la_banque_409_et_un_autre_remboursement_reste_possible() throws Exception {
        String id = captured();
        UUID refundId = UUID.randomUUID();
        when(switchClient.refund(id, refundId.toString(), 5000)).thenThrow(http(HttpStatus.CONFLICT));

        refund(id, refundId, 5000).andExpect(status().isConflict());
        assertThat(reload(id).getPendingRefundId()).isNull();
        assertThat(reload(id).getRefundableCents()).isEqualTo(8000);
    }

    // --- Switch sans réponse (ACQUIRER_TIMEOUT) ---

    @Test
    void etat_inconnu_relu_d_abord_puis_annule_apres_18_s() {
        String recent = unanswered(10);
        String old = unanswered(20);
        when(switchClient.getState(anyString())).thenThrow(new ResourceAccessException("timeout"));
        when(switchClient.cancel(old, CancelReason.ACQUIRER_TIMEOUT)).thenReturn(state(old, "ANNULEE", false));

        assertThat(service.findUnanswered()).containsExactly(old, recent);
        service.resolveUnanswered(recent);
        service.resolveUnanswered(old);

        verify(switchClient, never()).cancel(eq(recent), any());
        assertThat(reload(recent).getStatus()).isEqualTo(TransactionStatus.EN_ATTENTE);
        assertThat(reload(old).getStatus()).isEqualTo(TransactionStatus.ANNULEE);
    }

    @Test
    void etat_retrouve_a_la_relecture_pas_d_annulation() {
        String authorized = unanswered(20);
        String otp = unanswered(20);
        when(switchClient.getState(authorized)).thenReturn(state(authorized, "AUTORISEE", false));
        when(switchClient.getState(otp)).thenReturn(state(otp, "EN_ATTENTE", true));

        service.resolveUnanswered(authorized);
        service.resolveUnanswered(otp);

        verify(switchClient, never()).cancel(anyString(), any());
        assertThat(reload(authorized).getStatus()).isEqualTo(TransactionStatus.AUTORISEE);
        assertThat(service.findUnanswered()).isEmpty();
    }

    @Test
    void demande_toute_recente_pas_encore_relue() {
        unanswered(2);
        assertThat(service.findUnanswered()).isEmpty();
    }
}
