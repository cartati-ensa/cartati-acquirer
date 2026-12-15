package com.cartati.merchant.transaction;

import com.cartati.merchant.transaction.dto.CreateTransactionRequest;
import com.cartati.merchant.transaction.dto.TransactionResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.util.Optional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TransactionServiceTest {

    @Mock TransactionRepository repository;
    @InjectMocks TransactionService service;

    private CreateTransactionRequest request() {
        return new CreateTransactionRequest("M1", "CMD-001", 1500, "MAD", "4111111111111111");
    }

    @Test
    void create_nouvelle_transaction_en_attente_avec_id_et_pan_masque() {
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001"))
            .thenReturn(Optional.empty());

        TransactionResponse response = service.create(request());

        assertThat(response.transactionId()).isNotBlank();
        assertThat(response.status()).isEqualTo(TransactionStatus.EN_ATTENTE);
        assertThat(response.amountCents()).isEqualTo(1500L);
        assertThat(response.maskedPan()).isEqualTo("4111********1111");
        assertThat(response.maskedPan()).doesNotContain("4111111111111111");
        verify(repository, times(1)).save(any(Transaction.class));
    }

    @Test
    void create_meme_demande_deux_fois_ne_cree_qu_une_transaction() {
        Transaction existante = new Transaction("M1", "CMD-001", 1500, "MAD", "4111********1111");
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001"))
            .thenReturn(Optional.of(existante));

        TransactionResponse response = service.create(request());

        assertThat(response.transactionId()).isEqualTo(existante.getTransactionId());
        verify(repository, never()).save(any());
    }

    @Test
    void maskPan_garde_les_4_premiers_et_4_derniers_chiffres() {
        assertThat(TransactionService.maskPan("4111111111111111")).isEqualTo("4111********1111");
    }

    @Test
    void les_identifiants_generes_sont_uniques() {
        Transaction a = new Transaction("M1", "A", 100, "MAD", "4111********1111");
        Transaction b = new Transaction("M1", "B", 100, "MAD", "4111********1111");

        assertThat(a.getTransactionId()).isNotEqualTo(b.getTransactionId());
    }
}
