package com.cartati.merchant.transaction.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** Code à usage unique saisi par le porteur (paiement en ligne). Jamais journalisé. */
public record OtpRequest(@NotBlank @Pattern(regexp = "\\d{6}") String otp) {

    @Override public String toString() {
        return "OtpRequest[otp=******]";
    }
}
