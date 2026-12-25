package com.cartati.merchant.client;

/** CFL-58 : motifs d'annulation envoyés par A (contrat A→B, CancelRequest). */
public enum CancelReason {
    /** Le commerçant annule depuis son espace. */
    MERCHANT_CANCEL,
    /** Le switch n'a pas répondu et l'état reste inconnu après relecture. */
    ACQUIRER_TIMEOUT
}
