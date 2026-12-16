package com.cartati.merchant.customer;

/** E-mail inconnu ou mot de passe faux, sans dire lequel → 401 INVALID_CREDENTIALS. */
public class InvalidCredentialsException extends RuntimeException {
    public InvalidCredentialsException() {
        super("E-mail ou mot de passe incorrect");
    }
}
