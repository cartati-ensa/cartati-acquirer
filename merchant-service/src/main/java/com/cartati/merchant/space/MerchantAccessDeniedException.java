package com.cartati.merchant.space;

/** Espace commerçant : appelant non commerçant, non rattaché, ou opération réservée à l'administrateur. */
public class MerchantAccessDeniedException extends RuntimeException {
    public MerchantAccessDeniedException(String message) {
        super(message);
    }
}
