package com.cartati.merchant.customer;

/** Trop de mots de passe faux → 423 ACCOUNT_LOCKED, le temps du blocage. */
public class AccountLockedException extends RuntimeException {
    public AccountLockedException() {
        super("Trop de tentatives : compte bloqué 15 minutes. Réessayez plus tard.");
    }
}
