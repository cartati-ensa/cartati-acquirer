package com.cartati.merchant.transaction;

public enum TransactionStatus {
    EN_ATTENTE, AUTORISEE, REFUSEE, ANNULEE, CAPTUREE, REMBOURSEE;

    public boolean canTransitionTo(TransactionStatus next) {
        return switch (this) {
            case EN_ATTENTE -> next == AUTORISEE || next == REFUSEE || next == ANNULEE;
            case AUTORISEE  -> next == CAPTUREE || next == ANNULEE;
            case CAPTUREE   -> next == REMBOURSEE;
            case REFUSEE, ANNULEE, REMBOURSEE -> false;
        };
    }
}

