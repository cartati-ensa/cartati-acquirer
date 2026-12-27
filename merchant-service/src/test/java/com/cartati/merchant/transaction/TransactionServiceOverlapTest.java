package com.cartati.merchant.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.cartati.merchant.client.SwitchClient;
import com.cartati.merchant.client.dto.SwitchResponse;
import com.cartati.merchant.metrics.PaymentMetrics;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

/**
 * CFL-48 (point 2) : application d'une réponse sur relecture fraîche, protection de l'état final et
 * reprise optimiste bornée sans rappel réseau ni consommation d'essai OTP supplémentaire.
 */
@ExtendWith(MockitoExtension.class)
class TransactionServiceOverlapTest {

    private static final String MASKED = "411111******1111";

    @Mock TransactionRepository repository;
    @Mock SwitchClient switchClient;
    @Mock PaymentMetrics metrics;
    @InjectMocks TransactionService service;

    private Transaction newTx() {
        return new Transaction("M1", "CMD-" + System.nanoTime(), new BigDecimal("15.00"), "MAD", MASKED);
    }

    private static void setTransactionId(Transaction t, String id) throws Exception {
        Field f = Transaction.class.getDeclaredField("transactionId");
        f.setAccessible(true);
        f.set(t, id);
    }

    private static SwitchResponse resp(String id, String status, boolean otpRequired, String authCode, String decline) {
        return new SwitchResponse(id, status, decline, authCode, otpRequired, null, null, MASKED, 1500L, "MAD",
                Instant.now());
    }

    /** Une réponse EN_ATTENTE arrivée tardivement ne doit pas rétrograder une décision finale. */
    @Test
    void latePendingDoesNotDowngradeFinalDecision() throws Exception {
        Transaction pending = newTx();
        pending.applyDecision(TransactionStatus.EN_ATTENTE, null, true, null, null, null);
        String id = pending.getTransactionId();

        Transaction finalized = newTx();
        setTransactionId(finalized, id);
        finalized.applyDecision(TransactionStatus.AUTORISEE, null, false, "A1B2C3", null, null);

        // 1er findById : précontrôle de getState (EN_ATTENTE) ; 2e : relecture dans applyDecision (déjà AUTORISEE)
        when(repository.findById(id)).thenReturn(Optional.of(pending), Optional.of(finalized));
        when(switchClient.getState(id)).thenReturn(resp(id, "EN_ATTENTE", true, null, null));

        var result = service.getState(id);

        assertThat(result.status()).isEqualTo(TransactionStatus.AUTORISEE); // état final préservé
        verify(repository, never()).saveAndFlush(any()); // aucune rétrogradation persistée
        verify(metrics, never()).recordStatusTransition(any(), any());
    }

    /** Un conflit optimiste à l'application est repris sans rappeler le réseau (pas d'essai OTP en plus). */
    @Test
    void optimisticConflictRetriesApplyWithoutCallingNetworkAgain() throws Exception {
        Transaction t = newTx();
        t.applyDecision(TransactionStatus.EN_ATTENTE, null, true, null, null, null);
        String id = t.getTransactionId();
        Transaction firstApply = newTx();
        setTransactionId(firstApply, id);
        firstApply.applyDecision(TransactionStatus.EN_ATTENTE, null, true, null, null, null);
        Transaction retryApply = newTx();
        setTransactionId(retryApply, id);
        retryApply.applyDecision(TransactionStatus.EN_ATTENTE, null, true, null, null, null);

        when(repository.findById(id)).thenReturn(Optional.of(t), Optional.of(firstApply), Optional.of(retryApply));
        when(switchClient.submitOtp(id, "482913")).thenReturn(resp(id, "AUTORISEE", false, "A1B2C3", null));
        // 1re sauvegarde en conflit, 2e réussie
        when(repository.saveAndFlush(any()))
                .thenThrow(new ObjectOptimisticLockingFailureException(Transaction.class, id))
                .thenReturn(retryApply);

        var result = service.submitOtp(id, "482913");

        assertThat(result.status()).isEqualTo(TransactionStatus.AUTORISEE);
        verify(switchClient, times(1)).submitOtp(id, "482913"); // réseau appelé une seule fois
        verify(repository, times(2)).saveAndFlush(any());        // relecture + réapplication bornée
        verify(metrics, times(1)).recordStatusTransition(TransactionStatus.EN_ATTENTE,
                TransactionStatus.AUTORISEE);
    }
}
