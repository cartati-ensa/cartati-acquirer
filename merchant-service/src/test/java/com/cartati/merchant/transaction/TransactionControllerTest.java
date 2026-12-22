package com.cartati.merchant.transaction;

import com.cartati.merchant.transaction.dto.TransactionResponse;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import java.time.Instant;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import com.cartati.merchant.transaction.SwitchCallException;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(TransactionController.class)
class TransactionControllerTest {

    @Autowired MockMvc mockMvc;
    @MockBean TransactionService service;

    private static final String URL = "/api/transactions";

    /**
     * Capture les events de log BRUTS (avant le masquage de l'appender CONSOLE) sur le logger
     * racine, au niveau INFO retenu en production (logback-spring.xml). C'est à ce niveau que
     * le WARN de DefaultHandlerExceptionResolver recopiait la valeur rejetée : on vérifie qu'elle
     * n'y figure plus, sans masquer le problème en abaissant la verbosité du framework.
     */
    private ListAppender<ILoggingEvent> logs;
    private Logger rootLogger;
    private Level previousLevel;

    @BeforeEach
    void attachLogCapture() {
        rootLogger = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        previousLevel = rootLogger.getLevel();
        rootLogger.setLevel(Level.INFO);
        logs = new ListAppender<>();
        logs.start();
        rootLogger.addAppender(logs);
    }

    @AfterEach
    void detachLogCapture() {
        rootLogger.detachAppender(logs);
        logs.stop();
        rootLogger.setLevel(previousLevel);
    }

    /** true si {@code needle} apparaît dans un message formaté ou une exception consignée. */
    private boolean logsContain(String needle) {
        return logs.list.stream().anyMatch(e ->
            (e.getFormattedMessage() != null && e.getFormattedMessage().contains(needle))
            || throwableProxyContains(e.getThrowableProxy(), needle));
    }

    private boolean throwableProxyContains(IThrowableProxy proxy, String needle) {
        for (IThrowableProxy p = proxy; p != null; p = p.getCause()) {
            if (p.getMessage() != null && p.getMessage().contains(needle)) {
                return true;
            }
        }
        return false;
    }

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
            TransactionStatus.EN_ATTENTE, null, Instant.parse("2026-12-15T10:00:00Z"), false, null, null, null);
        when(service.create(any())).thenReturn(response);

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
        when(service.create(any())).thenThrow(new IdempotencyConflictException("M1", "CMD-001"));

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
            TransactionStatus.AUTORISEE, null, Instant.parse("2026-12-15T10:00:00Z"), false, "AUTH-001", null, null);
        when(service.create(any())).thenReturn(response);

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(json(1500, "MAD", "4111111111111111")))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("AUTORISEE"));
    }

    @Test
    void post_valide_switch_timeout_retourne_503() throws Exception {
        when(service.create(any()))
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
        when(service.getState("uuid-123")).thenReturn(new TransactionResponse(
            "uuid-123", "M1", "CMD-001", 1500, "MAD", "411111******1111",
            TransactionStatus.EN_ATTENTE, null, Instant.parse("2026-12-15T10:00:00Z"), true, null,
            Instant.parse("2026-12-15T10:05:00Z"), null));

        mockMvc.perform(get(URL + "/uuid-123"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("EN_ATTENTE"))
            .andExpect(jsonPath("$.otpRequired").value(true));
    }

    @Test
    void get_transaction_inconnue_retourne_404() throws Exception {
        when(service.getState("inconnu")).thenThrow(new TransactionNotFoundException("inconnu"));

        mockMvc.perform(get(URL + "/inconnu"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("TRANSACTION_NOT_FOUND"));
    }

    @Test
    void otp_valide_retourne_200() throws Exception {
        when(service.submitOtp("uuid-123", "482913")).thenReturn(new TransactionResponse(
            "uuid-123", "M1", "CMD-001", 1500, "MAD", "411111******1111",
            TransactionStatus.AUTORISEE, null, Instant.parse("2026-12-15T10:00:00Z"), false, "AUTH-001", null, null));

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
    void montant_decimal_en_centimes_retourne_400_sans_troncature() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"merchantId":"M1","orderReference":"CMD-001","amountCents":1500.5,"currency":"MAD",
                     "cardNumber":"4111111111111111","expiryMonth":12,"expiryYear":2030,"cvv":"123"}
                    """))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    // --- Confidentialité des erreurs de validation : la valeur rejetée ne doit JAMAIS fuiter ---
    // Sentinelles fictives, volontairement distinctives et invalides.

    @Test
    void otp_mal_forme_ne_fuite_ni_dans_les_logs_ni_dans_la_reponse() throws Exception {
        String otpSentinel = "OTPLEAK9z";   // échoue \\d{6}

        MvcResult result = mockMvc.perform(post(URL + "/uuid-123/otp")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"otp\":\"" + otpSentinel + "\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
            .andReturn();

        verifyNoInteractions(service);
        assertThat(result.getResponse().getContentAsString()).doesNotContain(otpSentinel);
        assertThat(logsContain(otpSentinel)).as("OTP rejeté présent dans les logs").isFalse();
    }

    @Test
    void pan_et_cvv_mal_formes_ne_fuitent_ni_dans_les_logs_ni_dans_la_reponse() throws Exception {
        String panSentinel = "4111CARDLEAK1111";  // échoue \\d{13,19}
        String cvvSentinel = "CVVLEAK";            // échoue \\d{3,4}

        MvcResult result = mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"merchantId":"M1","orderReference":"CMD-001","amountCents":1500,"currency":"MAD",
                     "cardNumber":"%s","expiryMonth":12,"expiryYear":2030,"cvv":"%s"}
                    """.formatted(panSentinel, cvvSentinel)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
            .andReturn();

        verifyNoInteractions(service);
        String body = result.getResponse().getContentAsString();
        assertThat(body).doesNotContain(panSentinel).doesNotContain(cvvSentinel);
        assertThat(logsContain(panSentinel)).as("PAN rejeté présent dans les logs").isFalse();
        assertThat(logsContain(cvvSentinel)).as("CVV rejeté présent dans les logs").isFalse();
    }

    @Test
    void corps_json_illisible_ne_fuite_pas_la_valeur_saisie() throws Exception {
        String otpSentinel = "OTPJSONLEAK9";  // chaîne JSON non terminée -> parse error

        MvcResult result = mockMvc.perform(post(URL + "/uuid-123/otp")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"otp\":\"" + otpSentinel))   // JSON tronqué volontairement
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
            .andReturn();

        verifyNoInteractions(service);
        assertThat(result.getResponse().getContentAsString()).doesNotContain(otpSentinel);
        assertThat(logsContain(otpSentinel)).as("valeur du JSON illisible présente dans les logs").isFalse();
    }

    /** Le contrat A→B n'accepte que 16 chiffres : refuser ici évite une transaction bloquée EN_ATTENTE. */
    @Test
    void carte_de_15_ou_19_chiffres_retourne_400_sans_creer_de_transaction() throws Exception {
        for (String pan : new String[] {"378282246310005", "4000000000000000006"}) {
            mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(json(1500, "MAD", pan)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        verifyNoInteractions(service);
    }
}
