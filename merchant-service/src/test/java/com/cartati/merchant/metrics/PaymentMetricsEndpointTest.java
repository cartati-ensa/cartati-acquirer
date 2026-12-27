package com.cartati.merchant.metrics;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cartati.merchant.money.Money;
import com.cartati.merchant.transaction.Transaction;
import com.cartati.merchant.transaction.TransactionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
        "management.endpoints.web.exposure.include=health,info,prometheus",
        "management.prometheus.metrics.export.enabled=true"
})
@AutoConfigureMockMvc
class PaymentMetricsEndpointTest {

    @Autowired MockMvc mockMvc;
    @Autowired TransactionRepository repository;
    @Autowired PaymentMetrics metrics;

    @Test
    void prometheusEndpointExportsPaymentGaugesAndSwitchHistogram() throws Exception {
        repository.deleteAll();
        repository.saveAndFlush(new Transaction("M1", "metrics-endpoint-test",
                Money.fromCents(1500), "MAD", "411111******1111"));
        metrics.refreshCurrentPayments();
        metrics.measureSwitchCall(PaymentMetrics.SwitchOperation.AUTHORIZE, () -> "ok");

        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "cartati_payments_current{status=\"EN_ATTENTE\"} 1.0")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "cartati_payment_operation_duration_seconds_bucket{operation=\"authorize\"")));
    }
}
