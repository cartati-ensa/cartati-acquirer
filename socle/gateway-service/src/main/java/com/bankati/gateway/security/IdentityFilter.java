package com.bankati.gateway.security;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.Optional;

/**
 * Transmet aux services l'identité lue dans le jeton que Spring Security a vérifié ({@link SecurityConfig}).
 *
 * <ol>
 *   <li>X-User-Id et X-User-Role envoyés par l'appelant sont toujours supprimés, même sur une route publique ;</li>
 *   <li>CFL-19 : 401 si le compte a été bloqué depuis l'émission du jeton ;</li>
 *   <li>les deux en-têtes sont remplis avec le jeton.</li>
 * </ol>
 */
@Component
public class IdentityFilter implements GlobalFilter, Ordered {

    private static final String USER_ID_HEADER = "X-User-Id";
    private static final String USER_ROLE_HEADER = "X-User-Role";

    private final AccountStatusClient accountStatus;

    public IdentityFilter(AccountStatusClient accountStatus) {
        this.accountStatus = accountStatus;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerWebExchange sanitized = withIdentity(exchange, null);
        return verifiedToken().flatMap(token -> token
                .map(jwt -> forward(sanitized, chain, jwt))
                .orElseGet(() -> chain.filter(sanitized))); // route publique
    }

    private static Mono<Optional<Jwt>> verifiedToken() {
        return ReactiveSecurityContextHolder.getContext()
                .map(SecurityContext::getAuthentication)
                .ofType(JwtAuthenticationToken.class)
                .map(authentication -> Optional.of(authentication.getToken()))
                .defaultIfEmpty(Optional.empty());
    }

    private Mono<Void> forward(ServerWebExchange sanitized, GatewayFilterChain chain, Jwt jwt) {
        ServerWebExchange identified = withIdentity(sanitized, jwt);
        String path = sanitized.getRequest().getURI().getPath();
        // user-service vérifie lui-même le compte pour ses propres routes
        if (path.startsWith("/api/auth/") || path.equals("/api/users") || path.startsWith("/api/users/")) {
            return chain.filter(identified);
        }
        return accountStatus.isActive(jwt.getSubject()).flatMap(active -> {
            if (active) {
                return chain.filter(identified);
            }
            // 401 : le jeton ne vaut plus rien, les applications ramènent à la connexion
            sanitized.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
            return sanitized.getResponse().setComplete();
        });
    }

    /** Sans jeton, les en-têtes d'identité sont seulement supprimés. */
    private static ServerWebExchange withIdentity(ServerWebExchange exchange, Jwt jwt) {
        ServerHttpRequest request = exchange.getRequest().mutate()
                .headers(headers -> {
                    headers.remove(USER_ID_HEADER);
                    headers.remove(USER_ROLE_HEADER);
                    if (jwt != null) {
                        headers.set(USER_ID_HEADER, jwt.getSubject());
                        headers.set(USER_ROLE_HEADER, jwt.getClaimAsString("role"));
                    }
                })
                .build();
        return exchange.mutate().request(request).build();
    }

    @Override
    public int getOrder() {
        // Après CorrelationIdFilter (HIGHEST_PRECEDENCE) mais avant le routage
        return Ordered.HIGHEST_PRECEDENCE + 1;
    }
}
