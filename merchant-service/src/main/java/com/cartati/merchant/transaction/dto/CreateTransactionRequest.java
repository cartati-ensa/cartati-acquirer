package com.cartati.merchant.transaction.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

public record CreateTransactionRequest(
    @NotBlank String merchantId,
    @NotBlank String orderReference,
    @Positive long amountCents,
    @NotBlank @Pattern(regexp = "MAD", message = "seule la devise MAD est acceptée") String currency,
    @NotBlank @Pattern(regexp = "\\d{13,19}") String cardNumber) {

    @Override public String toString() {            // ne JAMAIS logger le PAN complet
        return "CreateTransactionRequest[merchantId=%s, orderReference=%s, amountCents=%d]"
            .formatted(merchantId, orderReference, amountCents);
    }
}
