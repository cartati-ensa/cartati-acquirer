package com.cartati.merchant.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class LoggingContextFilterTest {

    private final LoggingContextFilter filter = new LoggingContextFilter();

    @Test
    void metLesIdentifiantsDansLeMdcPendantLaRequeteEtLesRetireApres() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Correlation-Id", "corr-123");
        request.addHeader("X-Transaction-Id", "3f6c1a52-8e4b-4d1f-9a7e-2b5c6d7e8f90");
        Map<String, String> seen = new HashMap<>();

        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> {
            seen.put("correlationId", MDC.get("correlationId"));
            seen.put("transactionId", MDC.get("transactionId"));
        });

        assertThat(seen).containsEntry("correlationId", "corr-123")
                .containsEntry("transactionId", "3f6c1a52-8e4b-4d1f-9a7e-2b5c6d7e8f90");
        assertThat(MDC.get("correlationId")).isNull();
        assertThat(MDC.get("transactionId")).isNull();
    }

    @Test
    void ignoreUnEnTeteDangereux() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Transaction-Id", "abc\nFAUSSE LIGNE DE LOG");
        Map<String, String> seen = new HashMap<>();

        filter.doFilter(request, new MockHttpServletResponse(),
                (req, res) -> seen.put("transactionId", MDC.get("transactionId")));

        assertThat(seen.get("transactionId")).isNull();
    }
}
