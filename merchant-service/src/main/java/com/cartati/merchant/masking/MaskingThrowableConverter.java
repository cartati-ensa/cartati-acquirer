package com.cartati.merchant.masking;

import ch.qos.logback.classic.pattern.ExtendedThrowableProxyConverter;
import ch.qos.logback.classic.spi.IThrowableProxy;

/**
 * Masque aussi les stack traces : le message d'une exception peut contenir un PAN
 * (ex. une erreur de validation qui recopie la valeur reçue).
 * Branché dans {@code logback-spring.xml} sous le nom {@code %maskedEx}.
 */
public class MaskingThrowableConverter extends ExtendedThrowableProxyConverter {

    @Override
    protected String throwableProxyToString(IThrowableProxy tp) {
        return PanMasker.maskSensitive(super.throwableProxyToString(tp));
    }
}
