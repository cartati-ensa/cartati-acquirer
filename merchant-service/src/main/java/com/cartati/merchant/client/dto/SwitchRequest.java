package com.cartati.merchant.client.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

/**
 * Corps de la requête POST /api/v1/authorizations (contrat A→B, CFL-21).
 * Champs obligatoires : transactionId, amount, currency, channel, merchant, requestedAt.
 * Exactement un des deux blocs card ou wallet doit être fourni.
 */
public record SwitchRequest(
        String transactionId,
        long amount,
        String currency,
        String channel,
        @JsonInclude(JsonInclude.Include.NON_NULL) CardData card,
        @JsonInclude(JsonInclude.Include.NON_NULL) WalletData wallet,
        MerchantData merchant,
        Instant requestedAt) {

    /** Paiement par carte (boutique ou terminal). */
    public SwitchRequest(String transactionId, long amount, String currency, String channel,
                         CardData card, MerchantData merchant, Instant requestedAt) {
        this(transactionId, amount, currency, channel, card, null, merchant, requestedAt);
    }

    /** CFL-37 : contenu du QR code du client (canal MOBILE_WALLET). A n'a jamais le numéro de carte. */
    public record WalletData(String token, String cryptogram) {
        @Override
        public String toString() {
            return "WalletData[redacted]";
        }
    }

    /** CVV absent du message au terminal (facultatif pour POS dans le contrat). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CardData(
            String pan,
            int expiryMonth,
            int expiryYear,
            String cvv) {}

    public record MerchantData(
            String merchantId,
            String name,
            String terminalId,
            String mcc,
            String country) {}
}
