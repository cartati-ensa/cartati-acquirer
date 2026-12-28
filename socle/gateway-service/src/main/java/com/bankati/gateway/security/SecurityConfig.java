package com.bankati.gateway.security;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.web.server.authentication.ServerBearerTokenAuthenticationConverter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.WebFilterChainProxy;
import org.springframework.security.web.server.authentication.HttpStatusServerEntryPoint;
import org.springframework.security.web.server.authentication.ServerAuthenticationConverter;
import org.springframework.security.web.server.firewall.ServerWebExchangeFirewall;
import org.springframework.security.web.server.firewall.StrictServerWebExchangeFirewall;
import org.springframework.security.web.server.savedrequest.NoOpServerRequestCache;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher.MatchResult;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * CFL-76 (d'abord CFL-33) : Spring Security vérifie le JWT à l'entrée du système.
 *
 * <ul>
 *   <li>route publique ({@link PublicRoutes}) : aucun jeton demandé ;</li>
 *   <li>jeton absent, mal signé ou expiré : 401 ;</li>
 *   <li>mot de passe provisoire : 403 partout, sauf pour le changer ;</li>
 *   <li>sinon {@link IdentityFilter} vérifie que le compte n'est pas bloqué et transmet l'identité.</li>
 * </ul>
 * Les rôles sont vérifiés par chaque service, avec l'identité transmise.
 */
@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    static final String CHANGE_PASSWORD_PATH = "/api/auth/change-password";

    @Bean
    SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http, ReactiveJwtDecoder jwtDecoder) {
        ServerAuthenticationEntryPoint unauthorized = new HttpStatusServerEntryPoint(HttpStatus.UNAUTHORIZED);
        ServerWebExchangeMatcher publicRoutes = exchange ->
                isPublic(exchange) ? MatchResult.match() : MatchResult.notMatch();
        return http
                // Ni session ni cookie : le jeton est envoyé à chaque requête, une attaque CSRF n'a rien à exploiter
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .requestCache(cache -> cache.requestCache(NoOpServerRequestCache.getInstance()))
                // CFL-56 : MobileAppCorsFilter s'en occupe
                .cors(ServerHttpSecurity.CorsSpec::disable)
                .authorizeExchange(routes -> routes
                        .matchers(publicRoutes).permitAll()
                        // Sonde de santé de Docker : seul health est exposé (application.yml)
                        .pathMatchers("/actuator/**").permitAll()
                        .pathMatchers(CHANGE_PASSWORD_PATH).authenticated()
                        .anyExchange().access((authentication, context) -> authentication
                                .map(user -> new AuthorizationDecision(hasOwnPassword(user)))))
                .oauth2ResourceServer(server -> server
                        .bearerTokenConverter(tokenOutsidePublicRoutes())
                        .authenticationEntryPoint(unauthorized)
                        .jwt(jwt -> jwt.jwtDecoder(jwtDecoder)))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler((exchange, denied) -> Mono.fromRunnable(
                                () -> exchange.getResponse().setStatusCode(HttpStatus.FORBIDDEN))))
                .build();
    }

    /**
     * Même secret et même algorithme que user-service : JJWT y choisit HS256, HS384 ou HS512 selon la longueur
     * du secret. N'accepter que HS256 refuserait tous les jetons signés avec un secret de 48 caractères ou plus.
     */
    @Bean
    ReactiveJwtDecoder jwtDecoder(JwtGatewayProperties properties) {
        byte[] secret = properties.getSecret().getBytes(StandardCharsets.UTF_8);
        MacAlgorithm algorithm = secret.length >= 64 ? MacAlgorithm.HS512
                : secret.length >= 48 ? MacAlgorithm.HS384 : MacAlgorithm.HS256;
        SecretKey key = new SecretKeySpec(secret, algorithm.getName().replace("HS", "HmacSHA"));
        NimbusReactiveJwtDecoder decoder =
                NimbusReactiveJwtDecoder.withSecretKey(key).macAlgorithm(algorithm).build();
        // Par défaut, Spring accepte un jeton 60 s après son expiration
        decoder.setJwtValidator(new JwtTimestampValidator(Duration.ZERO));
        return decoder;
    }

    /**
     * Pare-feu de Spring Security : les adresses suspectes sont refusées (400), puis la requête d'origine continue.
     * Celle qu'il renvoie a des en-têtes en lecture seule avec Spring 6.1 : la gateway ne pourrait plus y ajouter
     * X-Correlation-Id ni l'identité, et toutes les requêtes échoueraient.
     */
    @Bean
    static BeanPostProcessor gatewayFirewall() {
        StrictServerWebExchangeFirewall strict = new StrictServerWebExchangeFirewall();
        ServerWebExchangeFirewall firewall =
                exchange -> strict.getFirewalledExchange(exchange).thenReturn(exchange);
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof WebFilterChainProxy security) {
                    security.setFirewall(firewall);
                }
                return bean;
            }
        };
    }

    /** Un vieux jeton encore présent dans le navigateur ne doit empêcher ni de se connecter ni de payer. */
    private static ServerAuthenticationConverter tokenOutsidePublicRoutes() {
        ServerBearerTokenAuthenticationConverter bearer = new ServerBearerTokenAuthenticationConverter();
        return exchange -> isPublic(exchange) ? Mono.empty() : bearer.convert(exchange);
    }

    private static boolean isPublic(ServerWebExchange exchange) {
        return PublicRoutes.isPublic(
                exchange.getRequest().getMethod(), exchange.getRequest().getURI().getPath());
    }

    private static boolean hasOwnPassword(Authentication user) {
        return user instanceof JwtAuthenticationToken jwt
                && !Boolean.TRUE.equals(jwt.getToken().getClaimAsBoolean("mustChangePassword"));
    }
}
