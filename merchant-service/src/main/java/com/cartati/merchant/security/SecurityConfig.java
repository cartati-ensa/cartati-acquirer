package com.cartati.merchant.security;

import jakarta.servlet.DispatcherType;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;

import com.nimbusds.jose.jwk.source.ImmutableSecret;

/**
 * Spring Security (JWT) pour merchant-service.
 *
 * - API sans état : pas de session, pas de cookie, donc pas de CSRF ; pas de login formulaire ni Basic.
 * - /api/shop/auth/register et /login : publics. Le reste de /api/shop exige un JWT client (scope customer).
 * - /api/transactions : paiement en ligne public (le porteur est authentifié par sa banque : CVV, OTP) ;
 *   un JWT client facultatif rattache le paiement au compte. Un jeton invalide donne 401.
 * - Tout chemin non listé est refusé.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    SecretKey shopJwtKey(@Value("${shop.jwt.secret:}") String secret) {
        return ShopJwt.hmacKey(secret);
    }

    @Bean
    JwtEncoder shopJwtEncoder(SecretKey shopJwtKey) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(shopJwtKey));
    }

    @Bean
    JwtDecoder shopJwtDecoder(SecretKey shopJwtKey, RevokedTokenRepository revokedTokens) {
        return ShopJwt.decoder(shopJwtKey, revokedTokens);
    }

    /** Coût 12 : environ 250 ms par vérification, ce qui ralentit une attaque par dictionnaire. */
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .formLogin(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .requestCache(AbstractHttpConfigurer::disable)
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.FORWARD).permitAll()
                .requestMatchers(HttpMethod.POST, "/api/shop/auth/register", "/api/shop/auth/login").permitAll()
                .requestMatchers("/api/shop/**").hasAuthority("SCOPE_" + ShopJwt.SCOPE)
                .requestMatchers("/api/transactions", "/api/transactions/**").permitAll()
                .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info", "/actuator/prometheus").permitAll()
                .requestMatchers("/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**").permitAll()
                .requestMatchers("/error").permitAll()
                .anyRequest().denyAll())
            .oauth2ResourceServer(oauth -> oauth
                .bearerTokenResolver(shopBearerTokenResolver())
                .jwt(Customizer.withDefaults())
                .authenticationEntryPoint(ProblemResponses::unauthorized)
                .accessDeniedHandler(ProblemResponses::forbidden))
            .exceptionHandling(e -> e
                .authenticationEntryPoint(ProblemResponses::unauthorized)
                .accessDeniedHandler(ProblemResponses::forbidden));
        return http.build();
    }

    /**
     * Le jeton client n'est lu que là où il sert : /api/shop/** (sauf inscription et connexion,
     * pour qu'un vieux jeton n'empêche pas de se reconnecter) et la création d'un paiement.
     * Ailleurs (futur espace commerçant), l'en-tête Authorization porte le JWT de la banque, vérifié par la gateway.
     */
    static BearerTokenResolver shopBearerTokenResolver() {
        DefaultBearerTokenResolver delegate = new DefaultBearerTokenResolver();
        return request -> {
            String path = request.getRequestURI().substring(request.getContextPath().length());
            boolean publicAuth = path.equals("/api/shop/auth/register") || path.equals("/api/shop/auth/login");
            boolean shopRoute = path.startsWith("/api/shop/") && !publicAuth;
            boolean createPayment = "POST".equals(request.getMethod()) && path.equals("/api/transactions");
            return shopRoute || createPayment ? delegate.resolve(request) : null;
        };
    }
}
