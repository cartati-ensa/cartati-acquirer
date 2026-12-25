package com.cartati.merchant.space;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** CFL-37 : contenu du QR code du client (format : docs/qr-portefeuille.md). Transmis au switch, jamais stocké. */
public record QrPaymentRequest(
        @NotBlank @Size(max = 64) String orderReference,
        @Positive long amountCents,
        @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{8,64}") String token,
        @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{8,64}") String cryptogram) {

    @Override
    public String toString() {
        return "QrPaymentRequest[orderReference=%s, amountCents=%d]".formatted(orderReference, amountCents);
    }
}
