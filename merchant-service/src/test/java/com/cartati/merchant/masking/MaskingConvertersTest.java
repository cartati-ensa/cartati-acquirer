package com.cartati.merchant.masking;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import org.junit.jupiter.api.Test;

class MaskingConvertersTest {

    private final LoggerContext context = new LoggerContext();
    private final Logger logger = context.getLogger("test");

    @Test
    void leMessageFormateEstMasque() {
        LoggingEvent event = new LoggingEvent(Logger.class.getName(), logger, Level.INFO,
                "Autorisation carte {} cvv={}", null, new Object[]{"4970101234567890", "123"});

        String line = new MaskingMessageConverter().convert(event);

        assertThat(line).isEqualTo("Autorisation carte 497010******7890 cvv=***");
    }

    @Test
    void laStackTraceEstMasquee() {
        IllegalArgumentException error = new IllegalArgumentException("Carte refusée : 4970101234567890");
        LoggingEvent event = new LoggingEvent(Logger.class.getName(), logger, Level.ERROR,
                "Erreur", error, null);

        MaskingThrowableConverter converter = new MaskingThrowableConverter();
        converter.setContext(context);
        converter.start();
        String trace = converter.convert(event);

        assertThat(trace)
                .contains("497010******7890")
                .doesNotContain("4970101234567890");
    }
}
