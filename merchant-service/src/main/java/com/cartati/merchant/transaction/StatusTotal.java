package com.cartati.merchant.transaction;

import java.math.BigDecimal;

/** CFL-59 : total d'un statut, calculé par la base. Montants en dirhams (BigDecimal, règle commune n° 1). */
public record StatusTotal(TransactionStatus status, long count, BigDecimal amount, BigDecimal refunded) {

    /** SUM renvoie null quand aucune ligne n'a de montant (ex. aucun remboursement). */
    public StatusTotal {
        amount = amount == null ? BigDecimal.ZERO : amount;
        refunded = refunded == null ? BigDecimal.ZERO : refunded;
    }
}
