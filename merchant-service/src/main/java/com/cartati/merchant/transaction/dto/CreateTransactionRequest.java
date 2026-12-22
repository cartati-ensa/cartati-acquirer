package com.cartati.merchant.transaction.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Demande de paiement envoyée par la boutique (CFL-36).
 * La date d'expiration et le CVV ne sont jamais stockés ni journalisés :
 * ils sont seulement transmis au switch dans le corps de la requête (contrat A→B, CFL-21).
 * Formats alignés sur ce contrat : une valeur que le switch refuserait est rejetée ici en 400, avant de créer
 * une transaction qui resterait EN_ATTENTE.
 */
public record CreateTransactionRequest(
    @NotBlank @Size(max = 32) String merchantId,
    @NotBlank @Size(max = 64) String orderReference,
    @Positive long amountCents,
    @NotBlank @Pattern(regexp = "MAD", message = "seule la devise MAD est acceptée") String currency,
    @NotBlank @Pattern(regexp = "\\d{16}") String cardNumber,
    @Min(1) @Max(12) int expiryMonth,
    @Min(2026) @Max(2099) int expiryYear,
    @NotBlank @Pattern(regexp = "\\d{3}") String cvv) {

    @Override public String toString() {            // ne JAMAIS logger le PAN complet ni le CVV
        return "CreateTransactionRequest[merchantId=%s, orderReference=%s, amountCents=%d]"
            .formatted(merchantId, orderReference, amountCents);
    }
}
