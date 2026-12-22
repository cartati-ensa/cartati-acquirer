package com.bankati.gateway.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;

/**
 * CFL-33 – Filtre JWT global.
 *
 * Pour chaque requête :
 * 1. Supprime X-User-Id et X-User-Role envoyés par le client (ne jamais faire confiance à l'appelant).
 * 2. Laisse passer les routes publiques sans token (login, paiement en ligne : voir PublicRoutes).
 * 3. Pour toutes les autres routes : vérifie le JWT dans Authorization: Bearer <token>.
 * 4. Injecte X-User-Id et X-User-Role extraits du token vérifié.
 * 5. Rejette avec 401 si token absent, invalide ou expiré.
 * 6. Rejette avec 403 si token mustChangePassword=true et route != /api/auth/change-password.
 * 7. Rejette avec 401 si le compte a été bloqué depuis l'émission du token (CFL-19).
 */
@Component
public class JwtAuthenticationFilter implements GlobalFilter, Ordered {

    private static final String USER_ID_HEADER = "X-User-Id";
    private static final String USER_ROLE_HEADER = "X-User-Role";
    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String BEARER_PREFIX = "Bearer ";

    private static final String CHANGE_PASSWORD_PATH = "/api/auth/change-password";

    private final JwtGatewayProperties properties;
    private final AccountStatusClient accountStatus;

    public JwtAuthenticationFilter(JwtGatewayProperties properties, AccountStatusClient accountStatus) {
        this.properties = properties;
        this.accountStatus = accountStatus;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getPath();

        // Étape 1 : toujours supprimer les en-têtes d'identité venant du client
        ServerHttpRequest sanitized = exchange.getRequest().mutate()
                .headers(h -> {
                    h.remove(USER_ID_HEADER);
                    h.remove(USER_ROLE_HEADER);
                })
                .build();
        exchange = exchange.mutate().request(sanitized).build();

        // Étape 2 : routes publiques → pas de vérification JWT (voir PublicRoutes).
        // Correspondance exacte : avec startsWith, "/api/auth/login/../users" ou "/api/auth/loginX" passeraient sans token.
        if (PublicRoutes.isPublic(exchange.getRequest().getMethod(), path)) {
            return chain.filter(exchange);
        }

        // Étape 3 : extraire le token
        String authHeader = exchange.getRequest().getHeaders().getFirst(AUTHORIZATION_HEADER);
        if (authHeader == null || !authHeader.startsWith(BEARER_PREFIX)) {
            exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
            return exchange.getResponse().setComplete();
        }

        String token = authHeader.substring(BEARER_PREFIX.length());

        Claims claims;
        try {
            claims = Jwts.parser()
                    .verifyWith(secretKey())
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
        } catch (JwtException e) {
            exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
            return exchange.getResponse().setComplete();
        }

        // Étape 4 : token mustChangePassword → seul /api/auth/change-password est autorisé
        Boolean mustChangePassword = claims.get("mustChangePassword", Boolean.class);
        if (Boolean.TRUE.equals(mustChangePassword) && !CHANGE_PASSWORD_PATH.equals(path)) {
            exchange.getResponse().setStatusCode(HttpStatus.FORBIDDEN);
            return exchange.getResponse().setComplete();
        }

        // Étape 5 : injecter l'identité vérifiée dans les headers
        ServerHttpRequest enriched = exchange.getRequest().mutate()
                .header(USER_ID_HEADER, claims.getSubject())
                .header(USER_ROLE_HEADER, claims.get("role", String.class))
                .build();

        ServerWebExchange authenticated = exchange.mutate().request(enriched).build();

        // Étape 6 : compte bloqué depuis la connexion. user-service le vérifie lui-même pour ses propres routes.
        if (path.startsWith("/api/auth/") || path.equals("/api/users") || path.startsWith("/api/users/")) {
            return chain.filter(authenticated);
        }
        return accountStatus.isActive(claims.getSubject()).flatMap(active -> {
            if (active) {
                return chain.filter(authenticated);
            }
            // 401 : le jeton ne vaut plus rien, les applications ramènent à la connexion
            authenticated.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
            return authenticated.getResponse().setComplete();
        });
    }

    @Override
    public int getOrder() {
        // Après CorrelationIdFilter (HIGHEST_PRECEDENCE) mais avant le routage
        return Ordered.HIGHEST_PRECEDENCE + 1;
    }

    private SecretKey secretKey() {
        return Keys.hmacShaKeyFor(properties.getSecret().getBytes(StandardCharsets.UTF_8));
    }
}
