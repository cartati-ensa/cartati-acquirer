package com.cartati.merchant.space;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * CFL-37 : paiement au terminal. Pas de commerçant (c'est celui du compte connecté) ni de CVV : la carte est
 * présente. Le numéro complet et l'expiration sont transmis au switch, jamais stockés ni journalisés.
 */
public record TerminalPaymentRequest(
        @NotBlank @Size(max = 64) String orderReference,
        @Positive long amountCents,
        @NotBlank @Pattern(regexp = "\\d{16}") String cardNumber,
        @Min(1) @Max(12) int expiryMonth,
        @Min(2026) @Max(2099) int expiryYear) {

    @Override
    public String toString() { // ne JAMAIS logger le PAN complet
        return "TerminalPaymentRequest[orderReference=%s, amountCents=%d]".formatted(orderReference, amountCents);
    }
}
