package com.cartati.merchant.customer;

/** Adresse e-mail déjà associée à un compte → 409 EMAIL_ALREADY_USED. */
public class EmailAlreadyUsedException extends RuntimeException {
    public EmailAlreadyUsedException() {
        super("Un compte existe déjà avec cette adresse e-mail");
    }
}
