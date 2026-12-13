package com.cartati.merchant.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Met {@code correlationId} et {@code transactionId} dans le MDC pour que chaque ligne de log
 * de la requête les affiche (règle commune n° 2 : transactionId présent dans tous les logs).
 *
 * <p>Le service qui crée une transaction (CFL-34) appelle {@link #putTransactionId(String)}
 * dès que l'ID est généré ; le filtre nettoie le MDC à la fin de la requête.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class LoggingContextFilter extends OncePerRequestFilter {

    public static final String CORRELATION_ID_HEADER = "X-Correlation-Id";
    public static final String TRANSACTION_ID_HEADER = "X-Transaction-Id";
    public static final String CORRELATION_ID_KEY = "correlationId";
    public static final String TRANSACTION_ID_KEY = "transactionId";

    /** Valeur d'en-tête acceptée : pas de retour à la ligne ni de caractère exotique (injection de logs). */
    private static final Pattern SAFE_ID = Pattern.compile("^[A-Za-z0-9-]{1,64}$");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        try {
            putIfSafe(CORRELATION_ID_KEY, request.getHeader(CORRELATION_ID_HEADER));
            putIfSafe(TRANSACTION_ID_KEY, request.getHeader(TRANSACTION_ID_HEADER));
            chain.doFilter(request, response);
        } finally {
            MDC.remove(CORRELATION_ID_KEY);
            MDC.remove(TRANSACTION_ID_KEY);
        }
    }

    /** À appeler quand le transactionId est connu (création de transaction, appel au switch…). */
    public static void putTransactionId(String transactionId) {
        putIfSafe(TRANSACTION_ID_KEY, transactionId);
    }

    private static void putIfSafe(String key, String value) {
        if (value != null && SAFE_ID.matcher(value).matches()) {
            MDC.put(key, value);
        }
    }
}
