package com.cartati.merchant.transaction.dto;

import com.cartati.merchant.money.Money;
import com.cartati.merchant.transaction.Transaction;
import com.cartati.merchant.transaction.TransactionStatus;
import java.math.BigDecimal;
import java.time.Instant;

public record TransactionResponse(
    String transactionId, String merchantId, String orderReference,
    long amountCents, String currency, String maskedPan,
    TransactionStatus status, String refusalCode, Instant createdAt,
    boolean otpRequired, String authorizationCode,
    Instant otpExpiresAt, String message,
    Long capturedAmountCents, long refundedAmountCents,
    String pendingRefundId, Long pendingRefundAmountCents) {

    /** Transaction ni capturée ni remboursée. */
    public TransactionResponse(
            String transactionId, String merchantId, String orderReference,
            long amountCents, String currency, String maskedPan,
            TransactionStatus status, String refusalCode, Instant createdAt,
            boolean otpRequired, String authorizationCode,
            Instant otpExpiresAt, String message) {
        this(transactionId, merchantId, orderReference, amountCents, currency, maskedPan, status, refusalCode,
                createdAt, otpRequired, authorizationCode, otpExpiresAt, message, null, 0, null, null);
    }

    public static TransactionResponse from(Transaction t) {
        return new TransactionResponse(
            t.getTransactionId(), t.getMerchantId(), t.getOrderReference(),
            t.getAmountCents(), t.getCurrency(), t.getMaskedPan(),
            t.getStatus(), t.getRefusalCode(), t.getCreatedAt(),
            t.isOtpRequired(), t.getAuthorizationCode(),
            t.getOtpExpiresAt(), t.getMessage(),
            cents(t.getCapturedAmount()), Money.toCents(t.getRefundedAmount()),
            t.getPendingRefundId(), cents(t.getPendingRefundAmount()));
    }

    private static Long cents(BigDecimal amount) {
        return amount == null ? null : Money.toCents(amount);
    }
}
