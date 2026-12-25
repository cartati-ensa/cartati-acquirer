package com.cartati.merchant.transaction;

/** CFL-58 : montant nul, négatif ou supérieur à ce qui reste remboursable. */
public class InvalidRefundAmountException extends RuntimeException {
    public InvalidRefundAmountException(long requestedCents, long refundableCents) {
        super("Montant de remboursement invalide : " + requestedCents + " centimes demandés, "
                + refundableCents + " centimes encore remboursables");
    }
}
