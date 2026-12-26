package com.cartati.merchant.metrics;

import com.cartati.merchant.transaction.TransactionRepository;
import com.cartati.merchant.transaction.TransactionStatus;
import com.cartati.merchant.transaction.TransactionStatusCount;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
@EnableScheduling
public class PaymentMetrics {

    private static final Logger log = LoggerFactory.getLogger(PaymentMetrics.class);

    private final MeterRegistry registry;
    private final TransactionRepository repository;
    private final Counter paymentsCreated;
    private final Map<TransactionStatus, Counter> statusTransitions;
    private final Map<SwitchOperation, Timer> operationTimers;
    private final Map<SwitchOperation, Counter> upstreamTimeouts;
    private final AtomicReference<Map<TransactionStatus, Long>> currentCounts = new AtomicReference<>();
    private final Object gaugeRegistrationLock = new Object();
    private boolean currentGaugesRegistered;

    public PaymentMetrics(MeterRegistry registry, TransactionRepository repository) {
        this.registry = registry;
        this.repository = repository;
        this.paymentsCreated = Counter.builder("cartati.payments.created").register(registry);

        EnumMap<TransactionStatus, Counter> transitions = new EnumMap<>(TransactionStatus.class);
        for (TransactionStatus status : TransactionStatus.values()) {
            transitions.put(status, Counter.builder("cartati.payment.status.transitions")
                    .tag("status", status.name())
                    .register(registry));
        }
        this.statusTransitions = Collections.unmodifiableMap(transitions);

        EnumMap<SwitchOperation, Timer> timers = new EnumMap<>(SwitchOperation.class);
        EnumMap<SwitchOperation, Counter> timeouts = new EnumMap<>(SwitchOperation.class);
        for (SwitchOperation operation : SwitchOperation.values()) {
            timers.put(operation, Timer.builder("cartati.payment.operation.duration")
                    .tag("operation", operation.label)
                    .publishPercentileHistogram()
                    .register(registry));
            timeouts.put(operation, Counter.builder("cartati.upstream.timeouts")
                    .tag("upstream", "switch")
                    .tag("operation", operation.label)
                    .register(registry));
        }
        this.operationTimers = Collections.unmodifiableMap(timers);
        this.upstreamTimeouts = Collections.unmodifiableMap(timeouts);
    }

    public void recordPaymentCreated() {
        afterCommit(() -> paymentsCreated.increment());
    }

    public void recordStatusTransition(TransactionStatus previous, TransactionStatus next) {
        if (previous != next) {
            afterCommit(() -> statusTransitions.get(next).increment());
        }
    }

    public <T> T measureSwitchCall(SwitchOperation operation, Supplier<T> call) {
        Timer.Sample sample = Timer.start(registry);
        try {
            return call.get();
        } catch (RuntimeException failure) {
            if (isTimeout(failure)) {
                upstreamTimeouts.get(operation).increment();
            }
            throw failure;
        } finally {
            sample.stop(operationTimers.get(operation));
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void initializeCurrentPayments() {
        refreshCurrentPayments();
    }

    @Scheduled(fixedDelayString = "${cartati.metrics.payment-count-refresh-ms:30000}")
    public void refreshCurrentPayments() {
        final List<TransactionStatusCount> rows;
        try {
            rows = repository.currentCountsByStatus();
        } catch (DataAccessException failure) {
            log.error("Could not refresh payment status metrics; retaining last successful values ({})",
                    failure.getClass().getSimpleName());
            return;
        }

        EnumMap<TransactionStatus, Long> counts = new EnumMap<>(TransactionStatus.class);
        for (TransactionStatus status : TransactionStatus.values()) {
            counts.put(status, 0L);
        }
        for (TransactionStatusCount row : rows) {
            counts.put(row.status(), row.count());
        }
        Map<TransactionStatus, Long> snapshot = Collections.unmodifiableMap(counts);

        synchronized (gaugeRegistrationLock) {
            currentCounts.set(snapshot);
            if (!currentGaugesRegistered) {
                for (TransactionStatus status : TransactionStatus.values()) {
                    Gauge.builder("cartati.payments.current", this, metrics -> metrics.currentCount(status))
                            .tag("status", status.name())
                            .register(registry);
                }
                currentGaugesRegistered = true;
            }
        }
    }

    private double currentCount(TransactionStatus status) {
        Map<TransactionStatus, Long> snapshot = currentCounts.get();
        return snapshot == null ? Double.NaN : snapshot.getOrDefault(status, 0L);
    }

    private static boolean isTimeout(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SocketTimeoutException
                    || cause instanceof HttpTimeoutException
                    || cause instanceof TimeoutException) {
                return true;
            }
        }
        return false;
    }

    private static void afterCommit(Runnable recording) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            recording.run();
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            log.error("Payment metric was not recorded: active transaction has no synchronization");
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                recording.run();
            }
        });
    }

    public enum SwitchOperation {
        AUTHORIZE("authorize"),
        SUBMIT_OTP("submit_otp"),
        GET_STATE("get_state"),
        CAPTURE("capture"),
        CANCEL("cancel"),
        REFUND("refund");

        private final String label;

        SwitchOperation(String label) {
            this.label = label;
        }
    }
}
