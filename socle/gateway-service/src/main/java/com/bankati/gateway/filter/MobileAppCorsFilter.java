package com.bankati.gateway.filter;

import java.util.Set;

import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;

import reactor.core.publisher.Mono;

/**
 * CFL-56 : autorise l'application mobile (Capacitor). Sa page vient du téléphone, pas de notre domaine : sans ces
 * en-têtes, le système bloque ses appels.
 *
 * Seules les origines de Capacitor sont concernées. Le site web n'est pas touché : la configuration CORS de Spring
 * refuserait ses POST, car derrière Nginx son origine (https) diffère de l'adresse vue par la Gateway (http).
 * Le jeton reste exigé et vérifié comme pour le site ; aucun cookie n'est utilisé.
 */
@Component
public class MobileAppCorsFilter implements WebFilter, Ordered {

    /** Android (androidScheme https) puis iOS. */
    static final Set<String> APP_ORIGINS = Set.of("https://localhost", "capacitor://localhost");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        HttpHeaders request = exchange.getRequest().getHeaders();
        String origin = request.getOrigin();
        if (origin == null || !APP_ORIGINS.contains(origin)) {
            return chain.filter(exchange);
        }

        HttpHeaders response = exchange.getResponse().getHeaders();
        response.set(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin);
        response.add(HttpHeaders.VARY, HttpHeaders.ORIGIN);
        // Date : l'application s'en sert pour le compte à rebours des codes de paiement
        response.set(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, "Date, " + CorrelationIdFilter.HEADER);

        boolean preflight = HttpMethod.OPTIONS.equals(exchange.getRequest().getMethod())
                && request.containsKey(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD);
        if (!preflight) {
            return chain.filter(exchange);
        }
        response.set(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, "GET, POST, PUT, PATCH, DELETE");
        response.set(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, "Authorization, Content-Type");
        response.set(HttpHeaders.ACCESS_CONTROL_MAX_AGE, "3600");
        exchange.getResponse().setStatusCode(HttpStatus.NO_CONTENT);
        return exchange.getResponse().setComplete();
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
