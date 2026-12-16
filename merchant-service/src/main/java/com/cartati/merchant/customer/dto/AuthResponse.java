package com.cartati.merchant.customer.dto;

/** Jeton opaque à renvoyer dans Authorization: Bearer &lt;token&gt;. */
public record AuthResponse(String token, CustomerResponse customer) {
}
