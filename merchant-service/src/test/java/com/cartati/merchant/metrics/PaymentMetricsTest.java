package com.cartati.merchant.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.cartati.merchant.transaction.TransactionRepository;
import com.cartati.merchant.transaction.TransactionStatus;
import com.cartati.merchant.transaction.TransactionStatusCount;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.SocketTimeoutException;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.ResourceAccessException;

class PaymentMetricsTest {

    private SimpleMeterRegistry registry;
    private TransactionRepository repository;
    private PaymentMetrics metrics;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        repository = mock(TransactionRepository.class);
        metrics = new PaymentMetrics(registry, repository);
    }

    @AfterEach
    void clearTransactionSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void currentStatusGaugesAreAbsentUntilARefreshSucceeds() {
        assertThat(registry.find("cartati.payments.current").gauge()).isNull();

        when(repository.currentCountsByStatus())
                .thenThrow(new DataAccessResourceFailureException("database unavailable"))
                .thenReturn(List.of(new TransactionStatusCount(TransactionStatus.AUTORISEE, 3)));
        metrics.refreshCurrentPayments();

        assertThat(registry.find("cartati.payments.current").gauge()).isNull();

        metrics.refreshCurrentPayments();

        assertThat(currentCount(TransactionStatus.AUTORISEE)).isEqualTo(3.0);
        for (TransactionStatus status : TransactionStatus.values()) {
            if (status != TransactionStatus.AUTORISEE) {
                assertThat(currentCount(status)).isZero();
            }
        }
    }

    @Test
    void aFailedRefreshRetainsTheLastSuccessfulSnapshot() {
        when(repository.currentCountsByStatus())
                .thenReturn(List.of(new TransactionStatusCount(TransactionStatus.EN_ATTENTE, 4)))
                .thenThrow(new DataAccessResourceFailureException("database unavailable"));

        metrics.refreshCurrentPayments();
        metrics.refreshCurrentPayments();

        assertThat(currentCount(TransactionStatus.EN_ATTENTE)).isEqualTo(4.0);
    }

    @Test
    void paymentCountersWaitForCommitAndAreNotRecordedAfterRollback() {
        beginTransaction();
        metrics.recordPaymentCreated();

        assertThat(registry.get("cartati.payments.created").counter().count()).isZero();
        List<TransactionSynchronization> callbacks = TransactionSynchronizationManager.getSynchronizations();
        callbacks.forEach(callback -> callback.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        assertThat(registry.get("cartati.payments.created").counter().count()).isZero();
        finishTransaction();

        beginTransaction();
        metrics.recordStatusTransition(TransactionStatus.EN_ATTENTE, TransactionStatus.AUTORISEE);
        callbacks = TransactionSynchronizationManager.getSynchronizations();
        callbacks.forEach(TransactionSynchronization::afterCommit);

        assertThat(registry.get("cartati.payment.status.transitions")
                .tag("status", "AUTORISEE").counter().count()).isEqualTo(1);
    }

    @Test
    void statusCounterIgnoresUnchangedStatusAndTimeoutNeedsATimeoutCause() {
        metrics.recordStatusTransition(TransactionStatus.EN_ATTENTE, TransactionStatus.EN_ATTENTE);

        assertThat(registry.get("cartati.payment.status.transitions")
                .tag("status", "EN_ATTENTE").counter().count()).isZero();

        assertThatThrownBy(() -> metrics.measureSwitchCall(PaymentMetrics.SwitchOperation.AUTHORIZE, () -> {
            throw new ResourceAccessException("request failed", new SocketTimeoutException("read timed out"));
        })).isInstanceOf(ResourceAccessException.class);

        assertThat(registry.get("cartati.upstream.timeouts")
                .tag("upstream", "switch").tag("operation", "authorize").counter().count()).isEqualTo(1);
        assertThat(registry.get("cartati.payment.operation.duration")
                .tag("operation", "authorize").timer().count()).isEqualTo(1);
    }

    private double currentCount(TransactionStatus status) {
        return registry.get("cartati.payments.current")
                .tag("status", status.name())
                .gauge()
                .value();
    }

    private static void beginTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
    }

    private static void finishTransaction() {
        TransactionSynchronizationManager.clearSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }
}
