package com.cartati.merchant.transaction;

/** Timeout ou erreur réseau vers le switch → transaction reste EN_ATTENTE. */
public class SwitchCallException extends RuntimeException {
    public SwitchCallException(String transactionId, Throwable cause) {
        super("Switch injoignable pour la transaction " + transactionId, cause);
    }
}
