package com.cartati.merchant.client;

import com.cartati.merchant.client.dto.SwitchRequest;
import com.cartati.merchant.client.dto.SwitchResponse;
import com.cartati.merchant.metrics.PaymentMetrics;
import com.cartati.merchant.transaction.TransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.time.Instant;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class SwitchClientTest {

    private MockRestServiceServer server;
    private SwitchClient switchClient;
    private SimpleMeterRegistry registry;
    private PaymentMetrics metrics;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        metrics = new PaymentMetrics(registry, org.mockito.Mockito.mock(TransactionRepository.class));
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        // Construit directement le RestClient sans passer par SwitchClient
        // pour éviter que SimpleClientHttpRequestFactory écrase l'intercepteur du mock.
        RestClient restClient = builder.baseUrl("http://localhost:8083").build();
        switchClient = new SwitchClient(restClient, metrics);
    }

    private SwitchRequest buildRequest(String txId) {
        return new SwitchRequest(
            txId,
            1500L,
            "MAD",
            "WEB",
            new SwitchRequest.CardData("4111111111111111", 12, 26, "123"),
            new SwitchRequest.MerchantData("M1", "Boutique", "TERM-01", "5411", "MA"),
            Instant.now()
        );
    }

    @Test
    void authorize_envoie_la_requete_et_retourne_la_reponse() {
        server.expect(requestTo("http://localhost:8083/api/v1/authorizations"))
              .andExpect(method(HttpMethod.POST))
              .andExpect(header("X-Transaction-Id", "uuid-001"))
              .andRespond(withSuccess(
                  "{\"transactionId\":\"uuid-001\",\"status\":\"AUTORISEE\",\"declineCode\":null," +
                  "\"authorizationCode\":\"AUTH-001\",\"otpRequired\":false,\"maskedPan\":\"411111******1111\"," +
                  "\"amount\":1500,\"currency\":\"MAD\",\"respondedAt\":\"2026-01-01T00:00:00Z\"}",
                  MediaType.APPLICATION_JSON));

        SwitchResponse resp = switchClient.authorize(buildRequest("uuid-001"));

        assertThat(resp.status()).isEqualTo("AUTORISEE");
        assertThat(resp.transactionId()).isEqualTo("uuid-001");
        server.verify();
    }

    @Test
    void authorize_propage_exception_en_cas_de_timeout() {
        server.expect(requestTo("http://localhost:8083/api/v1/authorizations"))
              .andRespond(withException(new IOException("timeout")));

        assertThatThrownBy(() -> switchClient.authorize(buildRequest("uuid-002")))
            .isInstanceOf(Exception.class);
        assertThat(registry.get("cartati.upstream.timeouts")
                .tag("upstream", "switch").tag("operation", "authorize").counter().count()).isZero();
    }

    @Test
    void authorize_compte_un_timeout_socket_reel() {
        server.expect(requestTo("http://localhost:8083/api/v1/authorizations"))
                .andRespond(withException(new SocketTimeoutException("read timed out")));

        assertThatThrownBy(() -> switchClient.authorize(buildRequest("uuid-timeout")))
                .isInstanceOf(Exception.class);

        assertThat(registry.get("cartati.upstream.timeouts")
                .tag("upstream", "switch").tag("operation", "authorize").counter().count()).isEqualTo(1);
        assertThat(registry.get("cartati.payment.operation.duration")
                .tag("operation", "authorize").timer().count()).isEqualTo(1);
    }

    @Test
    void submitOtp_envoie_l_otp_au_bon_chemin() {
        server.expect(requestTo("http://localhost:8083/api/v1/authorizations/uuid-003/otp"))
              .andExpect(method(HttpMethod.POST))
              .andExpect(header("X-Transaction-Id", "uuid-003"))
              .andExpect(jsonPath("$.otp").value("482913"))
              .andRespond(withSuccess(
                  "{\"transactionId\":\"uuid-003\",\"status\":\"AUTORISEE\",\"declineCode\":null," +
                  "\"authorizationCode\":\"AUTH-003\",\"otpRequired\":false,\"maskedPan\":\"411111******1111\"," +
                  "\"amount\":1500,\"currency\":\"MAD\",\"respondedAt\":\"2026-01-01T00:00:00Z\"}",
                  MediaType.APPLICATION_JSON));

        SwitchResponse resp = switchClient.submitOtp("uuid-003", "482913");

        assertThat(resp.status()).isEqualTo("AUTORISEE");
        server.verify();
    }

    @Test
    void capture_envoie_le_montant_en_centimes_au_bon_chemin() {
        server.expect(requestTo("http://localhost:8083/api/v1/authorizations/uuid-004/capture"))
              .andExpect(method(HttpMethod.POST))
              .andExpect(header("X-Transaction-Id", "uuid-004"))
              .andExpect(jsonPath("$.amount").value(1500))
              .andRespond(withSuccess(
                  "{\"transactionId\":\"uuid-004\",\"status\":\"CAPTUREE\",\"declineCode\":null," +
                  "\"message\":null,\"authorizationCode\":null,\"otpRequired\":false,\"otpExpiresAt\":null," +
                  "\"maskedPan\":\"411111******1111\",\"amount\":1500,\"capturedAmount\":1500," +
                  "\"refundedAmount\":null,\"currency\":\"MAD\",\"respondedAt\":\"2026-01-01T00:00:00Z\"}",
                  MediaType.APPLICATION_JSON));

        SwitchResponse resp = switchClient.capture("uuid-004", 1500L);

        assertThat(resp.status()).isEqualTo("CAPTUREE");
        assertThat(resp.amount()).isEqualTo(1500L);
        server.verify();
    }

    @Test
    void cancel_envoie_le_motif_au_bon_chemin() {
        server.expect(requestTo("http://localhost:8083/api/v1/authorizations/uuid-005/cancel"))
              .andExpect(method(HttpMethod.POST))
              .andExpect(header("X-Transaction-Id", "uuid-005"))
              .andExpect(jsonPath("$.reason").value("ACQUIRER_TIMEOUT"))
              .andRespond(withSuccess("{\"transactionId\":\"uuid-005\",\"status\":\"ANNULEE\",\"amount\":1500}",
                  MediaType.APPLICATION_JSON));

        assertThat(switchClient.cancel("uuid-005", CancelReason.ACQUIRER_TIMEOUT).status()).isEqualTo("ANNULEE");
        server.verify();
    }

    @Test
    void refund_envoie_refundId_et_montant_au_bon_chemin() {
        server.expect(requestTo("http://localhost:8083/api/v1/authorizations/uuid-006/refunds"))
              .andExpect(method(HttpMethod.POST))
              .andExpect(header("X-Transaction-Id", "uuid-006"))
              .andExpect(jsonPath("$.refundId").value("r-1"))
              .andExpect(jsonPath("$.amount").value(500))
              .andRespond(withSuccess("{\"transactionId\":\"uuid-006\",\"refundId\":\"r-1\"," +
                  "\"refundStatus\":\"ACCEPTE\",\"amount\":500,\"transactionStatus\":\"CAPTUREE\"," +
                  "\"refundedAmount\":700}", MediaType.APPLICATION_JSON));

        assertThat(switchClient.refund("uuid-006", "r-1", 500L).refundedAmount()).isEqualTo(700L);
        server.verify();
    }

    @Test
    void correlationId_transmis_au_switch_quand_il_est_connu() {
        RestClient.Builder builder = RestClient.builder().requestInterceptor(SwitchClient::forwardCorrelationId);
        MockRestServiceServer mock = MockRestServiceServer.bindTo(builder).build();
        SwitchClient client = new SwitchClient(builder.baseUrl("http://localhost:8083").build(), metrics);
        mock.expect(requestTo("http://localhost:8083/api/v1/authorizations/uuid-9"))
            .andExpect(header("X-Correlation-Id", "corr-42"))
            .andRespond(withSuccess("{\"transactionId\":\"uuid-9\",\"status\":\"EN_ATTENTE\"}",
                    MediaType.APPLICATION_JSON));

        org.slf4j.MDC.put("correlationId", "corr-42");
        try {
            client.getState("uuid-9");
        } finally {
            org.slf4j.MDC.remove("correlationId");
        }
        mock.verify();
    }
}
