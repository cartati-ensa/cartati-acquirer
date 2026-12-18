package com.cartati.merchant.transaction.dto;

import com.cartati.merchant.transaction.Transaction;
import com.cartati.merchant.transaction.TransactionStatus;
import java.time.Instant;

public record TransactionResponse(
    String transactionId, String merchantId, String orderReference,
    long amountCents, String currency, String maskedPan,
    TransactionStatus status, String refusalCode, Instant createdAt,
    boolean otpRequired, String authorizationCode,
    Instant otpExpiresAt, String message) {

    public static TransactionResponse from(Transaction t) {
        return new TransactionResponse(
            t.getTransactionId(), t.getMerchantId(), t.getOrderReference(),
            t.getAmountCents(), t.getCurrency(), t.getMaskedPan(),
            t.getStatus(), t.getRefusalCode(), t.getCreatedAt(),
            t.isOtpRequired(), t.getAuthorizationCode(),
            t.getOtpExpiresAt(), t.getMessage());
    }
}
