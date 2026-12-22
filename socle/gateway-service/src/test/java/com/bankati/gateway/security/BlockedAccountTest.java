package com.bankati.gateway.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** CFL-19 : un compte bloqué ne garde pas l'accès avec un jeton encore valide. */
class BlockedAccountTest {

    private static final String SECRET = "secret-de-test-de-plus-de-32-caracteres";
    private static final String USER = "11111111-1111-1111-1111-111111111111";
    private static final String BANK = "/api/v1/cardholder/accounts/me";

    private final AtomicInteger calls = new AtomicInteger();
    private volatile HttpStatus userServiceStatus = HttpStatus.OK;
    private boolean forwarded;
    private JwtAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        JwtGatewayProperties properties = new JwtGatewayProperties();
        properties.setSecret(SECRET);
        filter = new JwtAuthenticationFilter(properties, newClient());
    }

    private AccountStatusClient newClient() {
        return new AccountStatusClient(WebClient.builder().exchangeFunction(request -> {
            calls.incrementAndGet();
            assertThat(request.url().getPath()).isEqualTo("/api/users/me");
            assertThat(request.headers().getFirst("X-User-Id")).isEqualTo(USER);
            return Mono.just(ClientResponse.create(userServiceStatus).build());
        }));
    }

    private HttpStatus call(String path) {
        String token = Jwts.builder().subject(USER).claim("role", "CLIENT").claim("mustChangePassword", false)
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8))).compact();
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get(path).header("Authorization", "Bearer " + token));
        forwarded = false;
        filter.filter(exchange, next -> {
            forwarded = true;
            assertThat(next.getRequest().getHeaders().getFirst("X-User-Id")).isEqualTo(USER);
            return Mono.empty();
        }).block();
        return exchange.getResponse().getStatusCode() == null
                ? null : HttpStatus.valueOf(exchange.getResponse().getStatusCode().value());
    }

    @Test
    void compte_actif_passe_et_le_statut_est_garde_en_cache() {
        call(BANK);
        assertThat(forwarded).isTrue();
        call(BANK);
        assertThat(forwarded).isTrue();
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    void compte_bloque_est_refuse_malgre_un_jeton_valide() {
        userServiceStatus = HttpStatus.FORBIDDEN;
        assertThat(call(BANK)).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(forwarded).isFalse();
    }

    @Test
    void panne_de_user_service_ne_coupe_pas_les_sessions() {
        userServiceStatus = HttpStatus.SERVICE_UNAVAILABLE;
        call(BANK);
        assertThat(forwarded).isTrue();
    }

    @Test
    void routes_de_user_service_sans_double_verification() {
        call("/api/users/me");
        assertThat(forwarded).isTrue();
        assertThat(calls.get()).isZero();
    }
}
