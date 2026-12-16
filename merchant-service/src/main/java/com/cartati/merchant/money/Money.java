package com.cartati.merchant.money;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Règle commune n° 1 du cahier des charges : montants en centimes (entier) dans les messages,
 * BigDecimal dans le code. Toute conversion passe par ici ; jamais de double.
 *
 * Montant en dirhams, toujours à l'échelle 2 (ex. 15,00 MAD = new BigDecimal("15.00")).
 */
public final class Money {

    public static final int SCALE = 2;

    private Money() {}

    /** 1500 centimes → 15.00 */
    public static BigDecimal fromCents(long cents) {
        return BigDecimal.valueOf(cents, SCALE);
    }

    /**
     * 15.00 → 1500. Refuse un montant à plus de 2 décimales (ArithmeticException) plutôt que de l'arrondir :
     * un arrondi silencieux changerait le montant débité.
     */
    public static long toCents(BigDecimal amount) {
        return amount.setScale(SCALE, RoundingMode.UNNECESSARY).movePointRight(SCALE).longValueExact();
    }

    /** Comparaison de montants : 15.0 et 15.00 sont égaux (equals de BigDecimal les distingue). */
    public static boolean same(BigDecimal a, BigDecimal b) {
        return a.compareTo(b) == 0;
    }
}
