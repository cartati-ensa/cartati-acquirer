package com.cartati.merchant.customer;

/** Jeton absent, inconnu ou expiré → 401 UNAUTHENTICATED. */
public class UnauthenticatedException extends RuntimeException {
    public UnauthenticatedException() {
        super("Connexion requise");
    }
}
