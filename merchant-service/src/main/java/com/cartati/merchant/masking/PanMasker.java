package com.cartati.merchant.masking;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Masquage des données sensibles (CFL-60).
 *
 * <p>Règle commune n° 8 : le numéro de carte est masqué partout sauf chez l'émetteur ;
 * jamais de numéro complet, de CVV ni d'OTP dans les logs.
 *
 * <p>Format retenu (contrat A → B, champ {@code maskedPan}) : 6 premiers + 4 derniers chiffres,
 * par exemple {@code 4970101234567890 -> 497010******7890}.
 */
public final class PanMasker {

    private static final char MASK_CHAR = '*';
    private static final int VISIBLE_PREFIX = 6;
    private static final int VISIBLE_SUFFIX = 4;
    private static final int MIN_PAN_LENGTH = 13;
    private static final int MAX_PAN_LENGTH = 19;

    /** Suite de 13 à 19 chiffres isolée (pas collée à d'autres chiffres) : un PAN possible. */
    private static final Pattern PAN_IN_TEXT = Pattern.compile("(?<!\\d)\\d{13,19}(?!\\d)");

    /** "cvv": "123", "otp":"482913", "cryptogram" : "..." dans du JSON. */
    private static final Pattern SECRET_JSON_FIELD = Pattern.compile(
            "(\"(?:cvv|cvc|otp|cryptogram)\"\\s*:\\s*\")[^\"]*(\")",
            Pattern.CASE_INSENSITIVE);

    /** cvv=123, otp: 482913 (paramètres, toString(), messages libres). */
    private static final Pattern SECRET_KEY_VALUE = Pattern.compile(
            "\\b(cvv|cvc|otp|cryptogram)(\\s*[=:]\\s*)[^\\s,;&)\\]}\"]+",
            Pattern.CASE_INSENSITIVE);

    private static final String HIDDEN = "***";

    private PanMasker() {
    }

    /**
     * Masque un numéro de carte : 6 premiers et 4 derniers chiffres visibles.
     * Les espaces et tirets sont ignorés. Une valeur qui n'a pas la longueur d'un PAN
     * est entièrement masquée (on ne prend jamais le risque d'en laisser passer une partie).
     *
     * @return le PAN masqué, ou {@code null} si {@code pan} est {@code null}
     */
    public static String mask(String pan) {
        if (pan == null) {
            return null;
        }
        String digits = pan.replaceAll("[\\s-]", "");
        if (digits.length() < MIN_PAN_LENGTH || digits.length() > MAX_PAN_LENGTH
                || !digits.chars().allMatch(Character::isDigit)) {
            return HIDDEN;
        }
        int hidden = digits.length() - VISIBLE_PREFIX - VISIBLE_SUFFIX;
        return digits.substring(0, VISIBLE_PREFIX)
                + String.valueOf(MASK_CHAR).repeat(hidden)
                + digits.substring(digits.length() - VISIBLE_SUFFIX);
    }

    /**
     * Version « affichage » : seulement les 4 derniers chiffres ({@code **** **** **** 7890}),
     * pour les écrans commerçant.
     */
    public static String maskForDisplay(String pan) {
        String masked = mask(pan);
        if (masked == null || HIDDEN.equals(masked)) {
            return masked;
        }
        return "**** **** **** " + masked.substring(masked.length() - VISIBLE_SUFFIX);
    }

    /**
     * Filet de sécurité pour les logs : masque tout PAN possible, ainsi que les valeurs
     * de CVV, OTP et cryptogramme, dans un texte libre ou du JSON.
     */
    public static String maskSensitive(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String result = text;
        if (containsDigitRun(result)) {
            Matcher matcher = PAN_IN_TEXT.matcher(result);
            StringBuilder sb = new StringBuilder(result.length());
            while (matcher.find()) {
                matcher.appendReplacement(sb, Matcher.quoteReplacement(mask(matcher.group())));
            }
            matcher.appendTail(sb);
            result = sb.toString();
        }
        result = SECRET_JSON_FIELD.matcher(result).replaceAll("$1" + HIDDEN + "$2");
        result = SECRET_KEY_VALUE.matcher(result).replaceAll("$1$2" + HIDDEN);
        return result;
    }

    /** Évite le coût de la regex sur les messages sans longue suite de chiffres (la majorité). */
    private static boolean containsDigitRun(String text) {
        int run = 0;
        for (int i = 0; i < text.length(); i++) {
            if (Character.isDigit(text.charAt(i))) {
                if (++run >= MIN_PAN_LENGTH) {
                    return true;
                }
            } else {
                run = 0;
            }
        }
        return false;
    }
}
