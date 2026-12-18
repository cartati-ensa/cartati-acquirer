package com.cartati.merchant.client.dto;

import java.time.Instant;

/**
 * Corps de la réponse POST /api/v1/authorizations (contrat A→B, CFL-21).
 * declineCode présent uniquement si status = REFUSEE ou ANNULEE.
 */
public record SwitchResponse(
        String transactionId,
        String status,
        String declineCode,
        String authorizationCode,
        boolean otpRequired,
        Instant otpExpiresAt,
        String message,
        String maskedPan,
        long amount,
        String currency,
        Instant respondedAt) {}
