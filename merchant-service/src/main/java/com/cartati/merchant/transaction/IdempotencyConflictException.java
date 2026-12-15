package com.cartati.merchant.transaction;

/** Même (merchantId, orderReference) déjà utilisé avec un contenu différent → HTTP 409. */
public class IdempotencyConflictException extends RuntimeException {

    public IdempotencyConflictException(String merchantId, String orderReference) {
        super("La commande " + orderReference + " du commerçant " + merchantId
                + " existe déjà avec un contenu différent");
    }
}
