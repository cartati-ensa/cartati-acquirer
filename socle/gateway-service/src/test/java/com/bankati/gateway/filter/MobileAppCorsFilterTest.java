package com.bankati.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

import reactor.core.publisher.Mono;

class MobileAppCorsFilterTest {

    private final MobileAppCorsFilter filter = new MobileAppCorsFilter();
    private final AtomicBoolean forwarded = new AtomicBoolean();

    private MockServerWebExchange run(MockServerHttpRequest.BaseBuilder<?> request) {
        MockServerWebExchange exchange = MockServerWebExchange.from(request);
        filter.filter(exchange, next -> {
            forwarded.set(true);
            return Mono.empty();
        }).block();
        return exchange;
    }

    @Test
    void la_demande_prealable_de_l_application_est_acceptee_sans_jeton() {
        MockServerWebExchange exchange = run(MockServerHttpRequest.options("/api/v1/cardholder/cards")
                .header(HttpHeaders.ORIGIN, "https://localhost")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"));

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(exchange.getResponse().getHeaders().getAccessControlAllowOrigin()).isEqualTo("https://localhost");
        assertThat(exchange.getResponse().getHeaders().getFirst(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS))
                .contains("Authorization");
        assertThat(forwarded).isFalse();
    }

    @Test
    void un_appel_de_l_application_continue_vers_le_controle_du_jeton() {
        MockServerWebExchange exchange = run(MockServerHttpRequest.get("/api/v1/cardholder/cards")
                .header(HttpHeaders.ORIGIN, "capacitor://localhost"));

        assertThat(forwarded).isTrue();
        assertThat(exchange.getResponse().getHeaders().getAccessControlAllowOrigin()).isEqualTo("capacitor://localhost");
    }

    @Test
    void le_site_web_et_les_autres_origines_ne_changent_pas() {
        for (String origin : new String[] {"https://cartati-ensa.duckdns.org", "https://pirate.example"}) {
            forwarded.set(false);
            MockServerWebExchange exchange = run(MockServerHttpRequest.post("/api/auth/login")
                    .header(HttpHeaders.ORIGIN, origin));
            assertThat(forwarded).isTrue();
            assertThat(exchange.getResponse().getHeaders().getAccessControlAllowOrigin()).isNull();
        }
    }
}
