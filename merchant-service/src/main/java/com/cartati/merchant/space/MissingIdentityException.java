package com.cartati.merchant.space;

/** Appel sans identité injectée par la Gateway (jeton absent ou appel direct au service). */
public class MissingIdentityException extends RuntimeException {
    public MissingIdentityException() {
        super("Authentification requise");
    }
}
