package com.cartati.merchant.masking;

import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

/**
 * Remplace {@code %msg} dans les logs : le message est masqué avant d'être écrit.
 * Branché dans {@code logback-spring.xml} sous le nom {@code %maskedMsg}.
 */
public class MaskingMessageConverter extends MessageConverter {

    @Override
    public String convert(ILoggingEvent event) {
        return PanMasker.maskSensitive(super.convert(event));
    }
}
