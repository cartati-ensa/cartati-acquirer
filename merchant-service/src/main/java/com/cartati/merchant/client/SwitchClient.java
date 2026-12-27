package com.cartati.merchant.client;

import com.cartati.merchant.metrics.PaymentMetrics;
import com.cartati.merchant.metrics.PaymentMetrics.SwitchOperation;
import com.cartati.merchant.client.dto.SwitchRefundResponse;
import com.cartati.merchant.client.dto.SwitchRequest;
import com.cartati.merchant.client.dto.SwitchResponse;
import com.cartati.merchant.config.LoggingContextFilter;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.util.Map;

/**
 * Client HTTP vers le switch (contrat A→B, CFL-21).
 * Chemin : POST /api/v1/authorizations
 * En-tête obligatoire : X-Transaction-Id (contrat)
 * Timeout : switch.timeout-ms (défaut 8 000 ms selon contrat)
 */
@Component
public class SwitchClient {

    private final RestClient restClient;
    private final PaymentMetrics metrics;

    @Autowired
    public SwitchClient(
            RestClient.Builder builder,
            @Value("${switch.url}") String switchUrl,
            @Value("${switch.timeout-ms:8000}") int timeoutMs,
            PaymentMetrics metrics) {

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(timeoutMs);
        factory.setReadTimeout(timeoutMs);
        builder.requestFactory(factory);

        this.restClient = builder
                .baseUrl(switchUrl)
                .requestInterceptor(SwitchClient::forwardCorrelationId)
                .build();
        this.metrics = metrics;
    }

    /** Contrat A→B : X-Correlation-Id (posé par la Gateway) transmis inchangé, pour suivre un paiement de A à C. */
    static ClientHttpResponse forwardCorrelationId(HttpRequest request, byte[] body,
                                                   ClientHttpRequestExecution execution) throws IOException {
        String correlationId = MDC.get(LoggingContextFilter.CORRELATION_ID_KEY);
        if (correlationId != null) {
            request.getHeaders().set(LoggingContextFilter.CORRELATION_ID_HEADER, correlationId);
        }
        return execution.execute(request, body);
    }

    /** Constructeur pour les tests : RestClient déjà configuré (mock). */
    SwitchClient(RestClient restClient, PaymentMetrics metrics) {
        this.restClient = restClient;
        this.metrics = metrics;
    }

    /**
     * Envoie la demande d'autorisation au switch.
     * En cas de timeout ou erreur réseau, laisse remonter l'exception
     * → la transaction reste EN_ATTENTE côté A.
     */
    public SwitchResponse authorize(SwitchRequest request) {
        return metrics.measureSwitchCall(SwitchOperation.AUTHORIZE, () -> restClient.post()
                .uri("/api/v1/authorizations")
                .header("X-Transaction-Id", request.transactionId())
                .body(request)
                .retrieve()
                .body(SwitchResponse.class));
    }

    /** Envoie l'OTP saisi par le porteur (contrat A→B : POST /api/v1/authorizations/{id}/otp). */
    public SwitchResponse submitOtp(String transactionId, String otp) {
        return metrics.measureSwitchCall(SwitchOperation.SUBMIT_OTP, () -> restClient.post()
                .uri("/api/v1/authorizations/{transactionId}/otp", transactionId)
                .header("X-Transaction-Id", transactionId)
                .body(Map.of("otp", otp))
                .retrieve()
                .body(SwitchResponse.class));
    }

    /**
     * Lecture d'état (contrat A→B : GET /api/v1/authorizations/{id}). Permet de refléter une décision
     * prise côté émetteur sans action du porteur (ex. expiration d'un OTP jamais soumis).
     */
    public SwitchResponse getState(String transactionId) {
        return metrics.measureSwitchCall(SwitchOperation.GET_STATE, () -> restClient.get()
                .uri("/api/v1/authorizations/{transactionId}", transactionId)
                .header("X-Transaction-Id", transactionId)
                .retrieve()
                .body(SwitchResponse.class));
    }

    /**
     * CFL-70 : capture d'une transaction autorisée (contrat A→B :
     * POST /api/v1/authorizations/{id}/capture, corps {"amount": centimes}).
     */
    public SwitchResponse capture(String transactionId, long amountCents) {
        return metrics.measureSwitchCall(SwitchOperation.CAPTURE, () -> restClient.post()
                .uri("/api/v1/authorizations/{transactionId}/capture", transactionId)
                .header("X-Transaction-Id", transactionId)
                .body(Map.of("amount", amountCents))
                .retrieve()
                .body(SwitchResponse.class));
    }

    /** CFL-58 : annulation avant capture (contrat A→B : POST /api/v1/authorizations/{id}/cancel). */
    public SwitchResponse cancel(String transactionId, CancelReason reason) {
        return metrics.measureSwitchCall(SwitchOperation.CANCEL, () -> restClient.post()
                .uri("/api/v1/authorizations/{transactionId}/cancel", transactionId)
                .header("X-Transaction-Id", transactionId)
                .body(Map.of("reason", reason.name()))
                .retrieve()
                .body(SwitchResponse.class));
    }

    /**
     * CFL-58 : remboursement (contrat A→B : POST /api/v1/authorizations/{id}/refunds). Renvoyer le même
     * refundId ne rembourse pas deux fois.
     */
    public SwitchRefundResponse refund(String transactionId, String refundId, long amountCents) {
        return metrics.measureSwitchCall(SwitchOperation.REFUND, () -> restClient.post()
                .uri("/api/v1/authorizations/{transactionId}/refunds", transactionId)
                .header("X-Transaction-Id", transactionId)
                .body(Map.of("refundId", refundId, "amount", amountCents))
                .retrieve()
                .body(SwitchRefundResponse.class));
    }
}
