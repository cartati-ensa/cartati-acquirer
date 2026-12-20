package com.cartati.merchant.transaction;

/** CFL-70 : montant de capture nul, négatif ou supérieur au montant autorisé. */
public class InvalidCaptureAmountException extends RuntimeException {
    public InvalidCaptureAmountException(long requestedCents, long authorizedCents) {
        super("Montant de capture invalide : " + requestedCents + " centimes pour " + authorizedCents
                + " centimes autorisés (il doit être compris entre 1 et le montant autorisé)");
    }
}
