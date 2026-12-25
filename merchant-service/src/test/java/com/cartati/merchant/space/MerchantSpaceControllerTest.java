package com.cartati.merchant.space;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cartati.merchant.client.SwitchClient;
import com.cartati.merchant.client.dto.SwitchResponse;
import com.cartati.merchant.money.Money;
import com.cartati.merchant.transaction.Transaction;
import com.cartati.merchant.transaction.TransactionRepository;
import com.cartati.merchant.transaction.TransactionStatus;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

/** CFL-57 : espace commerçant (liste paginée, filtres, isolement entre commerçants, rattachement). */
@SpringBootTest
@AutoConfigureMockMvc
class MerchantSpaceControllerTest {

    private static final String LIST = "/api/transactions";

    @Autowired MockMvc mockMvc;
    @Autowired TransactionRepository transactions;
    @Autowired MerchantUserRepository merchantUsers;
    @MockBean SwitchClient switchClient;

    private final UUID merchantUser = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        transactions.deleteAll();
        merchantUsers.deleteAll();
        merchantUsers.save(new MerchantUser(merchantUser, "M-0001"));

        save("M-0001", "CMD-1", 1500, TransactionStatus.AUTORISEE, "2026-12-18T10:00:00Z");
        save("M-0001", "CMD-2", 2000, TransactionStatus.REFUSEE, "2026-12-19T09:00:00Z");
        save("M-0001", "CMD-3", 12000, TransactionStatus.AUTORISEE, "2026-12-20T08:00:00Z");
        save("M-0002", "AUTRE-1", 9900, TransactionStatus.AUTORISEE, "2026-12-20T08:30:00Z");
    }

    private Transaction save(String merchantId, String order, long cents, TransactionStatus status, String createdAt) {
        Transaction t = new Transaction(merchantId, order, Money.fromCents(cents), "MAD", "400000******1396");
        if (status != TransactionStatus.EN_ATTENTE) {
            t.applyDecision(status, status == TransactionStatus.REFUSEE ? "SOLDE_INSUFFISANT" : null, false,
                    status == TransactionStatus.AUTORISEE ? "AUTH-1" : null);
        }
        ReflectionTestUtils.setField(t, "createdAt", Instant.parse(createdAt));
        return transactions.save(t);
    }

    @Test
    void le_commercant_voit_ses_transactions_les_plus_recentes_d_abord_avec_PAN_masque() throws Exception {
        mockMvc.perform(get(LIST).header("X-User-Id", merchantUser).header("X-User-Role", "MERCHANT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content", hasSize(3)))
                .andExpect(jsonPath("$.content[0].orderReference").value("CMD-3"))
                .andExpect(jsonPath("$.content[2].orderReference").value("CMD-1"))
                .andExpect(jsonPath("$.content[0].maskedPan").value("400000******1396"))
                .andExpect(jsonPath("$.content[0].amountCents").value(12000));
    }

    @Test
    void filtre_par_statut() throws Exception {
        mockMvc.perform(get(LIST).param("status", "REFUSEE")
                        .header("X-User-Id", merchantUser).header("X-User-Role", "MERCHANT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].orderReference").value("CMD-2"))
                .andExpect(jsonPath("$.content[0].refusalCode").value("SOLDE_INSUFFISANT"));
    }

    @Test
    void filtre_par_dates_bornes_incluses() throws Exception {
        mockMvc.perform(get(LIST).param("from", "2026-12-19").param("to", "2026-12-19")
                        .header("X-User-Id", merchantUser).header("X-User-Role", "MERCHANT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].orderReference").value("CMD-2"));
        mockMvc.perform(get(LIST).param("from", "2026-12-19")
                        .header("X-User-Id", merchantUser).header("X-User-Role", "MERCHANT"))
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void pagination() throws Exception {
        mockMvc.perform(get(LIST).param("page", "1").param("size", "2")
                        .header("X-User-Id", merchantUser).header("X-User-Role", "MERCHANT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].orderReference").value("CMD-1"));
    }

    @Test
    void taille_de_page_plafonnee() throws Exception {
        mockMvc.perform(get(LIST).param("size", "100000")
                        .header("X-User-Id", merchantUser).header("X-User-Role", "MERCHANT"))
                .andExpect(jsonPath("$.size").value(MerchantSpaceService.MAX_PAGE_SIZE));
    }

    @Test
    void sans_identite_401_autre_role_403_non_rattache_403() throws Exception {
        mockMvc.perform(get(LIST)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(LIST).header("X-User-Id", merchantUser).header("X-User-Role", "CLIENT"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(LIST).header("X-User-Id", UUID.randomUUID()).header("X-User-Role", "MERCHANT"))
                .andExpect(status().isForbidden());
    }

    @Test
    void statut_inconnu_400() throws Exception {
        mockMvc.perform(get(LIST).param("status", "PIRATE")
                        .header("X-User-Id", merchantUser).header("X-User-Role", "MERCHANT"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rattachement_reserve_a_l_administrateur_puis_effectif() throws Exception {
        UUID newMerchantUser = UUID.randomUUID();
        String url = "/api/merchants/M-0002/users/" + newMerchantUser;

        mockMvc.perform(put(url).header("X-User-Id", UUID.randomUUID()).header("X-User-Role", "MERCHANT"))
                .andExpect(status().isForbidden());
        mockMvc.perform(put(url).header("X-User-Id", UUID.randomUUID()).header("X-User-Role", "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.merchantId").value("M-0002"));

        assertThat(merchantUsers.findById(newMerchantUser)).isPresent();
        mockMvc.perform(get(LIST).header("X-User-Id", newMerchantUser).header("X-User-Role", "MERCHANT"))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].orderReference").value("AUTRE-1"));
    }

    @Test
    void identifiant_commercant_invalide_400() throws Exception {
        mockMvc.perform(put("/api/merchants/M_01/users/" + UUID.randomUUID())
                        .header("X-User-Id", UUID.randomUUID()).header("X-User-Role", "ADMIN"))
                .andExpect(status().isBadRequest());
    }

    // --- CFL-70 : capture depuis l'espace commerçant ---

    private String capturable(String merchantId) {
        return save(merchantId, "CAP-" + merchantId, 4200, TransactionStatus.AUTORISEE, "2026-12-20T12:00:00Z")
                .getTransactionId();
    }

    @Test
    void le_commercant_capture_sa_transaction_autorisee() throws Exception {
        String id = capturable("M-0001");
        when(switchClient.capture(id, 4200L)).thenReturn(new SwitchResponse(
                id, "CAPTUREE", null, null, false, null, null, "400000******1396", 4200L, "MAD", Instant.now()));

        mockMvc.perform(post(LIST + "/" + id + "/capture")
                        .header("X-User-Id", merchantUser).header("X-User-Role", "MERCHANT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CAPTUREE"))
                .andExpect(jsonPath("$.authorizationCode").value("AUTH-1"));
        assertThat(transactions.findById(id).orElseThrow().getCapturedAmount()).isEqualByComparingTo("42.00");
    }

    @Test
    void capture_partielle_par_le_corps_et_montant_trop_eleve_400() throws Exception {
        String id = capturable("M-0001");
        when(switchClient.capture(id, 1000L)).thenReturn(new SwitchResponse(
                id, "CAPTUREE", null, null, false, null, null, "400000******1396", 4200L, "MAD", Instant.now()));

        mockMvc.perform(post(LIST + "/" + id + "/capture").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountCents\":999999}")
                        .header("X-User-Id", merchantUser).header("X-User-Role", "MERCHANT"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(LIST + "/" + id + "/capture").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountCents\":1000}")
                        .header("X-User-Id", merchantUser).header("X-User-Role", "MERCHANT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CAPTUREE"));
    }

    @Test
    void transaction_d_un_autre_commercant_404_sans_appel_au_switch() throws Exception {
        String other = capturable("M-0002");

        mockMvc.perform(post(LIST + "/" + other + "/capture")
                        .header("X-User-Id", merchantUser).header("X-User-Role", "MERCHANT"))
                .andExpect(status().isNotFound());
        verify(switchClient, never()).capture(anyString(), anyLong());
    }

    @Test
    void capture_sans_identite_401_et_role_client_403() throws Exception {
        String id = capturable("M-0001");
        mockMvc.perform(post(LIST + "/" + id + "/capture")).andExpect(status().isUnauthorized());
        mockMvc.perform(post(LIST + "/" + id + "/capture")
                        .header("X-User-Id", merchantUser).header("X-User-Role", "CLIENT"))
                .andExpect(status().isForbidden());
        verify(switchClient, never()).capture(anyString(), anyLong());
    }

    @Test
    void capture_d_une_transaction_refusee_409() throws Exception {
        String refused = transactions.findAll().stream()
                .filter(t -> "CMD-2".equals(t.getOrderReference())).findFirst().orElseThrow().getTransactionId();
        mockMvc.perform(post(LIST + "/" + refused + "/capture")
                        .header("X-User-Id", merchantUser).header("X-User-Role", "MERCHANT"))
                .andExpect(status().isConflict());
    }

    // ── CFL-37 : terminal ─────────────────────────────────────────────────────

    private static final String TERMINAL = "/api/transactions/terminal";
    private static final String CARD_PRESENT = """
            {"orderReference":"TPE-0001","amountCents":4500,"cardNumber":"4000001234561396","expiryMonth":9,"expiryYear":2030}
            """;

    @Test
    void terminal_envoie_un_paiement_POS_sans_cvv_pour_le_commercant_connecte() throws Exception {
        when(switchClient.authorize(org.mockito.ArgumentMatchers.any())).thenAnswer(call -> {
            com.cartati.merchant.client.dto.SwitchRequest sent = call.getArgument(0);
            return new SwitchResponse(sent.transactionId(), "AUTORISEE", null, "A1B2C3", false, null, null,
                    "400000******1396", 4500L, "MAD", Instant.now());
        });

        mockMvc.perform(post(TERMINAL).contentType(MediaType.APPLICATION_JSON).content(CARD_PRESENT)
                        .header("X-User-Id", merchantUser).header("X-User-Role", "MERCHANT"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("AUTORISEE"))
                .andExpect(jsonPath("$.merchantId").value("M-0001"))
                .andExpect(jsonPath("$.authorizationCode").value("A1B2C3"));

        var sent = org.mockito.ArgumentCaptor.forClass(com.cartati.merchant.client.dto.SwitchRequest.class);
        verify(switchClient).authorize(sent.capture());
        assertThat(sent.getValue().channel()).isEqualTo("POS");
        assertThat(sent.getValue().merchant().terminalId()).isEqualTo("TPE-01");
        assertThat(sent.getValue().card().cvv()).isNull();
    }

    /** Sans cela, n'importe qui paierait en ligne sans CVV ni code en se faisant passer pour un terminal. */
    @Test
    void terminal_reserve_au_commercant_connecte() throws Exception {
        mockMvc.perform(post(TERMINAL).contentType(MediaType.APPLICATION_JSON).content(CARD_PRESENT))
                .andExpect(status().isUnauthorized());
        for (String role : new String[] {"CLIENT", "AGENT", "ADMIN"}) {
            mockMvc.perform(post(TERMINAL).contentType(MediaType.APPLICATION_JSON).content(CARD_PRESENT)
                            .header("X-User-Id", merchantUser).header("X-User-Role", role))
                    .andExpect(status().isForbidden());
        }
        verify(switchClient, never()).authorize(org.mockito.ArgumentMatchers.any());
    }

    // ── CFL-37 : QR code du téléphone ─────────────────────────────────────────

    private static final String QR = """
            {"orderReference":"TPE-QR-1","amountCents":4500,"token":"tok_0123456789abcdef","cryptogram":"A1B2C3D4E5F6A7B8"}
            """;

    @Test
    void qr_envoie_un_paiement_mobile_sans_carte_et_retient_la_carte_masquee_de_la_banque() throws Exception {
        when(switchClient.authorize(org.mockito.ArgumentMatchers.any())).thenAnswer(call -> {
            com.cartati.merchant.client.dto.SwitchRequest sent = call.getArgument(0);
            return new SwitchResponse(sent.transactionId(), "AUTORISEE", null, "A1B2C3", false, null, null,
                    "400000******1396", 4500L, "MAD", Instant.now());
        });

        // Renvoyé à l'identique (réponse perdue) : même paiement, un seul appel au switch
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post(TERMINAL + "/qr").contentType(MediaType.APPLICATION_JSON).content(QR)
                            .header("X-User-Id", merchantUser).header("X-User-Role", "MERCHANT"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("AUTORISEE"))
                    .andExpect(jsonPath("$.maskedPan").value("400000******1396"));
        }

        var sent = org.mockito.ArgumentCaptor.forClass(com.cartati.merchant.client.dto.SwitchRequest.class);
        verify(switchClient).authorize(sent.capture());
        assertThat(sent.getValue().channel()).isEqualTo("MOBILE_WALLET");
        assertThat(sent.getValue().card()).isNull();
        assertThat(sent.getValue().wallet().token()).isEqualTo("tok_0123456789abcdef");
        // Contrat A→B : exactement un des deux blocs, l'autre est absent du message
        String json = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules()
                .writeValueAsString(sent.getValue());
        assertThat(json).contains("\"wallet\"").doesNotContain("\"card\"");
    }

    @Test
    void qr_refuse_garde_la_mention_telephone_et_reste_reserve_au_commercant() throws Exception {
        when(switchClient.authorize(org.mockito.ArgumentMatchers.any())).thenAnswer(call -> {
            com.cartati.merchant.client.dto.SwitchRequest sent = call.getArgument(0);
            return new SwitchResponse(sent.transactionId(), "REFUSEE", "SUSPICION_FRAUDE", null, false, null, null,
                    null, 4500L, "MAD", Instant.now());
        });
        mockMvc.perform(post(TERMINAL + "/qr").contentType(MediaType.APPLICATION_JSON).content(QR))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(TERMINAL + "/qr").contentType(MediaType.APPLICATION_JSON).content(QR)
                        .header("X-User-Id", merchantUser).header("X-User-Role", "CLIENT"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(TERMINAL + "/qr").contentType(MediaType.APPLICATION_JSON)
                        .content(QR.replace("tok_0123456789abcdef", "x y"))
                        .header("X-User-Id", merchantUser).header("X-User-Role", "MERCHANT"))
                .andExpect(status().isBadRequest());
        verify(switchClient, never()).authorize(org.mockito.ArgumentMatchers.any());

        mockMvc.perform(post(TERMINAL + "/qr").contentType(MediaType.APPLICATION_JSON).content(QR)
                        .header("X-User-Id", merchantUser).header("X-User-Role", "MERCHANT"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.refusalCode").value("SUSPICION_FRAUDE"))
                .andExpect(jsonPath("$.maskedPan").value("TELEPHONE"));
    }
}
