package com.cartati.merchant.transaction;

/** Aucune transaction avec cet identifiant → 404. */
public class TransactionNotFoundException extends RuntimeException {
    public TransactionNotFoundException(String transactionId) {
        super("Transaction introuvable : " + transactionId);
    }
}
