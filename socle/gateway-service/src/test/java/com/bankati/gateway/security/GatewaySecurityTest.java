package com.bankati.gateway.security;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * CFL-76 : la vraie gateway démarrée, devant un faux service qui note ce qu'il reçoit. Les jetons sont créés avec
 * JJWT, comme dans user-service.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "bankati.jwt.secret=" + GatewaySecurityTest.SECRET,
        "eureka.client.enabled=false",
        "management.tracing.enabled=false"
})
class GatewaySecurityTest {

    static final String SECRET = "secret-de-test-de-plus-de-32-caracteres";
    private static final String USER = "11111111-1111-1111-1111-111111111111";
    private static final String BANK = "/api/v1/cardholder/cards";
    private static final String PAYMENT = "/api/transactions/3f6c1a52-8e4b-4d1f-9a7e-2b5c6d7e8f90";

    private static final HttpServer SERVICE = startService();
    private static final HttpClient CLIENT = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    private static volatile Headers received;

    @LocalServerPort
    private int port;
    @MockBean
    private AccountStatusClient accountStatus;

    private static HttpServer startService() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/", exchange -> {
                received = exchange.getRequestHeaders();
                exchange.getRequestBody().readAllBytes();
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    @DynamicPropertySource
    static void everyRouteGoesToTheService(DynamicPropertyRegistry registry) {
        registry.add("spring.cloud.gateway.routes[0].id", () -> "service");
        registry.add("spring.cloud.gateway.routes[0].uri",
                () -> "http://localhost:" + SERVICE.getAddress().getPort());
        registry.add("spring.cloud.gateway.routes[0].predicates[0]", () -> "Path=/api/**");
    }

    @AfterAll
    static void stopService() {
        SERVICE.stop(0);
    }

    @BeforeEach
    void setUp() {
        received = null;
        when(accountStatus.isActive(anyString())).thenReturn(Mono.just(true));
    }

    private static String token(String secret, boolean mustChangePassword, long secondsLeft) {
        return Jwts.builder().subject(USER).claim("role", "CLIENT").claim("mustChangePassword", mustChangePassword)
                .issuedAt(new Date(System.currentTimeMillis() - 3_600_000))
                .expiration(new Date(System.currentTimeMillis() + secondsLeft * 1000))
                .signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8))).compact();
    }

    private int call(String method, String path, String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, "GET".equals(method)
                        ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString("{}"))
                // Identité inventée par l'appelant
                .header("X-User-Id", "pirate").header("X-User-Role", "ADMIN");
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return CLIENT.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Test
    void valid_token_reaches_the_service_with_the_verified_identity() throws Exception {
        assertThat(call("GET", BANK, token(SECRET, false, 60))).isEqualTo(200);
        assertThat(received.get("X-User-Id")).containsExactly(USER);
        assertThat(received.get("X-User-Role")).containsExactly("CLIENT");
        assertThat(received.getFirst("X-Correlation-Id")).isNotBlank();
        // L'émetteur revérifie le jeton lui-même
        assertThat(received.getFirst("Authorization")).startsWith("Bearer ");
    }

    @Test
    void missing_forged_or_expired_token_is_401() throws Exception {
        assertThat(call("GET", BANK, null)).isEqualTo(401);
        assertThat(call("GET", BANK, "pas-un-jeton")).isEqualTo(401);
        assertThat(call("GET", BANK, token("un-autre-secret-de-plus-de-32-caracteres", false, 60))).isEqualTo(401);
        assertThat(call("GET", BANK, token(SECRET, false, -5))).isEqualTo(401);
        assertThat(received).isNull();
    }

    @Test
    void temporary_password_only_allows_changing_it() throws Exception {
        String token = token(SECRET, true, 60);
        assertThat(call("GET", BANK, token)).isEqualTo(403);
        assertThat(received).isNull();
        assertThat(call("POST", "/api/auth/change-password", token)).isEqualTo(200);
        assertThat(received.get("X-User-Id")).containsExactly(USER);
    }

    @Test
    void change_password_still_needs_a_token() throws Exception {
        assertThat(call("POST", "/api/auth/change-password", null)).isEqualTo(401);
    }

    /** Boutique et connexion : sans jeton, ou avec un vieux jeton resté dans le navigateur. */
    @Test
    void public_routes_ignore_the_token_and_the_invented_identity() throws Exception {
        for (String token : new String[] {null, token(SECRET, false, -5), "pas-un-jeton"}) {
            received = null;
            assertThat(call("POST", "/api/auth/login", token)).isEqualTo(200);
            assertThat(call("POST", "/api/transactions", token)).isEqualTo(200);
            assertThat(call("GET", PAYMENT, token)).isEqualTo(200);
            assertThat(received.containsKey("X-User-Id")).isFalse();
            assertThat(received.containsKey("X-User-Role")).isFalse();
        }
        assertThat(call("GET", "/api/transactions", null)).isEqualTo(401);
    }

    @Test
    void blocked_account_is_401_even_with_a_valid_token() throws Exception {
        when(accountStatus.isActive(USER)).thenReturn(Mono.just(false));
        assertThat(call("GET", BANK, token(SECRET, false, 60))).isEqualTo(401);
        assertThat(received).isNull();
    }

    /** Le pare-feu de Spring Security reste actif : une adresse détournée n'atteint aucun service. */
    @Test
    void suspicious_path_is_rejected() throws Exception {
        assertThat(call("GET", "/api/transactions//" + USER, token(SECRET, false, 60))).isEqualTo(400);
        assertThat(received).isNull();
    }

    /** Sans cet accès, Docker croirait la gateway en panne et le déploiement serait annulé. */
    @Test
    void health_check_stays_open() throws Exception {
        assertThat(call("GET", "/actuator/health", null)).isNotIn(401, 403, 404);
    }

    /** JJWT choisit HS256, HS384 ou HS512 selon la longueur du secret : la gateway doit suivre. */
    @ParameterizedTest
    @ValueSource(ints = {32, 47, 48, 63, 64, 88})
    void every_secret_length_is_understood(int length) {
        String secret = "s".repeat(length);
        JwtGatewayProperties properties = new JwtGatewayProperties();
        properties.setSecret(secret);
        assertThat(new SecurityConfig().jwtDecoder(properties).decode(token(secret, false, 60)).block().getSubject())
                .isEqualTo(USER);
    }
}
