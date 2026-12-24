package com.cartati.merchant.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.micrometer.common.KeyValue;
import io.micrometer.observation.Observation;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.observation.ClientRequestObservationContext;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.net.URI;

/** CFL-63 : transactionId en tag des traces. */
class TracingConfigTest {

    private static final String ID = "11111111-1111-4111-8111-111111111111";

    private final TracingConfig config = new TracingConfig();

    @Test
    void callToTheSwitchIsTagged() {
        assertEquals(ID, tag(callToSwitch(ID)));
    }

    @Test
    void invalidIdIsNotATag() {
        assertNull(tag(callToSwitch("pas-un-uuid")));
    }

    @Test
    void healthChecksAreIgnored() {
        assertFalse(config.ignoreTechnicalCalls().test("http.server.requests", received("/actuator/health")));
        assertTrue(config.ignoreTechnicalCalls().test("http.server.requests", received("/api/transactions")));
    }

    @Test
    void eurekaCallsAreIgnored() {
        var eureka = new ClientRequestObservationContext(
                new MockClientHttpRequest(HttpMethod.PUT, URI.create("http://discovery-service:8761/eureka/apps/X")));
        assertFalse(config.ignoreTechnicalCalls().test("http.client.requests", eureka));
        assertTrue(config.ignoreTechnicalCalls().test("http.client.requests", callToSwitch(ID)));
    }

    private String tag(Observation.Context context) {
        KeyValue value = config.transactionIdTag().map(context).getHighCardinalityKeyValue("transactionId");
        return value == null ? null : value.getValue();
    }

    private static ClientRequestObservationContext callToSwitch(String transactionId) {
        MockClientHttpRequest request = new MockClientHttpRequest(HttpMethod.POST, URI.create("http://switch-service"));
        request.getHeaders().set("X-Transaction-Id", transactionId);
        return new ClientRequestObservationContext(request);
    }

    private static ServerRequestObservationContext received(String path) {
        return new ServerRequestObservationContext(new MockHttpServletRequest("GET", path), new MockHttpServletResponse());
    }
}
