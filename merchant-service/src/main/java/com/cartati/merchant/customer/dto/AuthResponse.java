package com.cartati.merchant.customer.dto;

import java.time.Instant;

/** JWT à renvoyer dans Authorization: Bearer, et sa date d'expiration. */
public record AuthResponse(String token, Instant expiresAt, CustomerResponse customer) {

    @Override
    public String toString() {
        return "AuthResponse[customer=" + customer + ", expiresAt=" + expiresAt + "]";
    }
}
