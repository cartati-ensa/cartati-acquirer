package com.cartati.merchant.transaction;

/** Opération impossible dans l'état actuel de la transaction (ex. OTP non attendu) → 409. */
public class InvalidTransactionStateException extends RuntimeException {
    public InvalidTransactionStateException(String message) {
        super(message);
    }
}
