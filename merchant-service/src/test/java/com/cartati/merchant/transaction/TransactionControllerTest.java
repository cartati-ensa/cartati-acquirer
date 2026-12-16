package com.cartati.merchant.transaction;

import com.cartati.merchant.transaction.dto.TransactionResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import java.time.Instant;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import com.cartati.merchant.transaction.SwitchCallException;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(TransactionController.class)
@org.springframework.context.annotation.Import(com.cartati.merchant.security.SecurityConfig.class)
class TransactionControllerTest {

    @Autowired MockMvc mockMvc;
    @MockBean TransactionService service;
    @MockBean com.cartati.merchant.security.RevokedTokenRepository revokedTokens;

    private static final String URL = "/api/transactions";

    private String json(long amount, String currency, String card) {
        return """
            {"merchantId":"M1","orderReference":"CMD-001",
             "amountCents":%d,"currency":"%s","cardNumber":"%s",
             "expiryMonth":12,"expiryYear":2030,"cvv":"123"}
            """.formatted(amount, currency, card);
    }

    @Test
    void post_valide_retourne_201() throws Exception {
        TransactionResponse response = new TransactionResponse(
            "uuid-123", "M1", "CMD-001", 1500, "MAD", "411111******1111",
            TransactionStatus.EN_ATTENTE, null, Instant.parse("2026-12-15T10:00:00Z"), false, null);
        when(service.create(any(), any())).thenReturn(response);

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(json(1500, "MAD", "4111111111111111")))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.transactionId").value("uuid-123"))
            .andExpect(jsonPath("$.status").value("EN_ATTENTE"))
            .andExpect(jsonPath("$.maskedPan").value("411111******1111"))
            .andExpect(jsonPath("$.cardNumber").doesNotExist());
    }

    @Test
    void montant_zero_retourne_400() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(json(0, "MAD", "4111111111111111")))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void montant_negatif_retourne_400() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(json(-100, "MAD", "4111111111111111")))
            .andExpect(status().isBadRequest());
    }

    @Test
    void devise_autre_que_MAD_retourne_400() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(json(1500, "USD", "4111111111111111")))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void conflit_d_idempotence_retourne_409() throws Exception {
        when(service.create(any(), any())).thenThrow(new IdempotencyConflictException("M1", "CMD-001"));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(json(9900, "MAD", "4111111111111111")))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
    }

    @Test
    void devise_invalide_retourne_400() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(json(1500, "mad", "4111111111111111")))
            .andExpect(status().isBadRequest());
    }

    @Test
    void numero_de_carte_invalide_retourne_400() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(json(1500, "MAD", "1234")))
            .andExpect(status().isBadRequest());
    }

    @Test
    void post_valide_switch_autorise_retourne_201_avec_statut_AUTORISEE() throws Exception {
        TransactionResponse response = new TransactionResponse(
            "uuid-123", "M1", "CMD-001", 1500, "MAD", "411111******1111",
            TransactionStatus.AUTORISEE, null, Instant.parse("2026-12-15T10:00:00Z"), false, "AUTH-001");
        when(service.create(any(), any())).thenReturn(response);

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(json(1500, "MAD", "4111111111111111")))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("AUTORISEE"));
    }

    @Test
    void post_valide_switch_timeout_retourne_503() throws Exception {
        when(service.create(any(), any()))
            .thenThrow(new SwitchCallException("uuid-123", new RuntimeException("timeout")));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(json(1500, "MAD", "4111111111111111")))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.code").value("SWITCH_UNAVAILABLE"));
    }

    @Test
    void cvv_absent_retourne_400() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"merchantId":"M1","orderReference":"CMD-001","amountCents":1500,
                     "currency":"MAD","cardNumber":"4111111111111111","expiryMonth":12,"expiryYear":2030}
                    """))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void mois_d_expiration_invalide_retourne_400() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"merchantId":"M1","orderReference":"CMD-001","amountCents":1500,"currency":"MAD",
                     "cardNumber":"4111111111111111","expiryMonth":13,"expiryYear":2030,"cvv":"123"}
                    """))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void get_transaction_existante_retourne_200() throws Exception {
        when(service.findById("uuid-123")).thenReturn(new TransactionResponse(
            "uuid-123", "M1", "CMD-001", 1500, "MAD", "411111******1111",
            TransactionStatus.EN_ATTENTE, null, Instant.parse("2026-12-15T10:00:00Z"), true, null));

        mockMvc.perform(get(URL + "/uuid-123"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("EN_ATTENTE"))
            .andExpect(jsonPath("$.otpRequired").value(true));
    }

    @Test
    void get_transaction_inconnue_retourne_404() throws Exception {
        when(service.findById("inconnu")).thenThrow(new TransactionNotFoundException("inconnu"));

        mockMvc.perform(get(URL + "/inconnu"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("TRANSACTION_NOT_FOUND"));
    }

    @Test
    void otp_valide_retourne_200() throws Exception {
        when(service.submitOtp("uuid-123", "482913")).thenReturn(new TransactionResponse(
            "uuid-123", "M1", "CMD-001", 1500, "MAD", "411111******1111",
            TransactionStatus.AUTORISEE, null, Instant.parse("2026-12-15T10:00:00Z"), false, "AUTH-001"));

        mockMvc.perform(post(URL + "/uuid-123/otp").contentType(MediaType.APPLICATION_JSON)
                .content("{\"otp\":\"482913\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("AUTORISEE"));
    }

    @Test
    void otp_mal_forme_retourne_400() throws Exception {
        mockMvc.perform(post(URL + "/uuid-123/otp").contentType(MediaType.APPLICATION_JSON)
                .content("{\"otp\":\"12ab\"}"))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void otp_non_attendu_retourne_409() throws Exception {
        when(service.submitOtp("uuid-123", "482913"))
            .thenThrow(new InvalidTransactionStateException("Aucun OTP attendu"));

        mockMvc.perform(post(URL + "/uuid-123/otp").contentType(MediaType.APPLICATION_JSON)
                .content("{\"otp\":\"482913\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    @Test
    void post_avec_jwt_client_rattache_le_paiement_au_compte() throws Exception {
        java.util.UUID customerId = java.util.UUID.randomUUID();
        TransactionResponse response = new TransactionResponse(
            "uuid-123", "M1", "CMD-001", 1500, "MAD", "411111******1111",
            TransactionStatus.AUTORISEE, null, Instant.parse("2026-12-15T10:00:00Z"), false, "AUTH-001");
        when(service.create(any(), org.mockito.ArgumentMatchers.eq(customerId))).thenReturn(response);

        mockMvc.perform(post(URL)
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt()
                    .jwt(j -> j.subject(customerId.toString())))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(1500, "MAD", "4111111111111111")))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("AUTORISEE"));
    }

    @Test
    void post_avec_jeton_invalide_retourne_401() throws Exception {
        mockMvc.perform(post(URL).header("Authorization", "Bearer faux").contentType(MediaType.APPLICATION_JSON)
                .content(json(1500, "MAD", "4111111111111111")))
            .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void montant_decimal_en_centimes_retourne_400_sans_troncature() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"merchantId":"M1","orderReference":"CMD-001","amountCents":1500.5,"currency":"MAD",
                     "cardNumber":"4111111111111111","expiryMonth":12,"expiryYear":2030,"cvv":"123"}
                    """))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
}
