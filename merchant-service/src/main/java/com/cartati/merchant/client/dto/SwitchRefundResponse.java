package com.cartati.merchant.client.dto;

import java.time.Instant;

/** CFL-58 : réponse de POST /api/v1/authorizations/{id}/refunds (contrat A→B, RefundResponse). */
public record SwitchRefundResponse(
        String transactionId,
        String refundId,
        String refundStatus,      // ACCEPTE ou REFUSE
        String declineCode,
        long amount,
        String transactionStatus,
        long refundedAmount,      // cumul après ce remboursement
        Instant respondedAt) {}
