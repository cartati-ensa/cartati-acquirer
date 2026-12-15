package com.cartati.merchant.transaction;

import com.cartati.merchant.transaction.dto.CreateTransactionRequest;
import com.cartati.merchant.transaction.dto.TransactionResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import java.util.Optional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TransactionServiceTest {

    private static final String MASKED = "411111******1111";

    @Mock TransactionRepository repository;
    @InjectMocks TransactionService service;

    private CreateTransactionRequest request() {
        return request(1500, "4111111111111111");
    }

    private CreateTransactionRequest request(long amount, String card) {
        return new CreateTransactionRequest("M1", "CMD-001", amount, "MAD", card);
    }

    @Test
    void create_nouvelle_transaction_en_attente_avec_id_et_pan_masque() {
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001"))
            .thenReturn(Optional.empty());

        TransactionResponse response = service.create(request());

        assertThat(response.transactionId()).isNotBlank();
        assertThat(response.status()).isEqualTo(TransactionStatus.EN_ATTENTE);
        assertThat(response.amountCents()).isEqualTo(1500L);
        assertThat(response.maskedPan()).isEqualTo(MASKED);
        assertThat(response.maskedPan()).doesNotContain("4111111111111111");
        verify(repository, times(1)).saveAndFlush(any(Transaction.class));
    }

    @Test
    void create_meme_demande_deux_fois_ne_cree_qu_une_transaction() {
        Transaction existante = new Transaction("M1", "CMD-001", 1500, "MAD", MASKED);
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001"))
            .thenReturn(Optional.of(existante));

        TransactionResponse response = service.create(request());

        assertThat(response.transactionId()).isEqualTo(existante.getTransactionId());
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void meme_commande_avec_un_montant_different_est_un_conflit() {
        Transaction existante = new Transaction("M1", "CMD-001", 1500, "MAD", MASKED);
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001"))
            .thenReturn(Optional.of(existante));

        assertThatThrownBy(() -> service.create(request(9900, "4111111111111111")))
            .isInstanceOf(IdempotencyConflictException.class);
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void meme_commande_avec_une_autre_carte_est_un_conflit() {
        Transaction existante = new Transaction("M1", "CMD-001", 1500, "MAD", MASKED);
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001"))
            .thenReturn(Optional.of(existante));

        assertThatThrownBy(() -> service.create(request(1500, "5500000000000004")))
            .isInstanceOf(IdempotencyConflictException.class);
    }

    @Test
    void deux_demandes_simultanees_renvoient_la_transaction_gagnante() {
        Transaction gagnante = new Transaction("M1", "CMD-001", 1500, "MAD", MASKED);
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001"))
            .thenReturn(Optional.empty())             // lecture avant insertion : rien
            .thenReturn(Optional.of(gagnante));       // relecture après la violation de contrainte
        when(repository.saveAndFlush(any(Transaction.class)))
            .thenThrow(new DataIntegrityViolationException("uk merchant_id/order_reference"));

        TransactionResponse response = service.create(request());

        assertThat(response.transactionId()).isEqualTo(gagnante.getTransactionId());
    }

    @Test
    void le_pan_est_masque_au_format_des_contrats_6_plus_4() {
        when(repository.findByMerchantIdAndOrderReference("M1", "CMD-001"))
            .thenReturn(Optional.empty());

        assertThat(service.create(request(1500, "4111 1111 1111 1111")).maskedPan()).isEqualTo(MASKED);
    }

    @Test
    void les_identifiants_generes_sont_uniques() {
        Transaction a = new Transaction("M1", "A", 100, "MAD", MASKED);
        Transaction b = new Transaction("M1", "B", 100, "MAD", MASKED);

        assertThat(a.getTransactionId()).isNotEqualTo(b.getTransactionId());
    }
}
