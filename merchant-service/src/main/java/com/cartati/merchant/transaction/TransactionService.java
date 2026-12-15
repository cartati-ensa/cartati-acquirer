package com.cartati.merchant.transaction;

import com.cartati.merchant.masking.PanMasker;
import com.cartati.merchant.transaction.dto.CreateTransactionRequest;
import com.cartati.merchant.transaction.dto.TransactionResponse;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Service
public class TransactionService {
    private static final Logger log = LoggerFactory.getLogger(TransactionService.class);
    private final TransactionRepository repository;

    public TransactionService(TransactionRepository repository) { this.repository = repository; }

    /**
     * Idempotence sur (merchantId, orderReference) :
     * <ul>
     *   <li>même commande, même contenu → la transaction existante est renvoyée (aucun doublon) ;</li>
     *   <li>même commande, contenu différent (montant, devise, carte) → 409 IDEMPOTENCY_CONFLICT ;</li>
     *   <li>deux demandes simultanées → la contrainte unique en base départage, la perdante relit la gagnante.</li>
     * </ul>
     * Pas de {@code @Transactional} ici : chaque appel au repository a sa propre transaction, ce qui permet
     * d'attraper la violation de contrainte au {@code saveAndFlush} puis de relire la ligne gagnante.
     */
    public TransactionResponse create(CreateTransactionRequest req) {
        String maskedPan = PanMasker.mask(req.cardNumber());

        Optional<Transaction> existing =
                repository.findByMerchantIdAndOrderReference(req.merchantId(), req.orderReference());
        if (existing.isPresent()) {
            return replay(existing.get(), req, maskedPan);
        }

        Transaction t = new Transaction(req.merchantId(), req.orderReference(),
                req.amountCents(), req.currency(), maskedPan);
        try {
            repository.saveAndFlush(t);
        } catch (DataIntegrityViolationException concurrentInsert) {
            // Une autre requête identique a créé la transaction entre notre lecture et notre insertion
            Transaction winner = repository
                    .findByMerchantIdAndOrderReference(req.merchantId(), req.orderReference())
                    .orElseThrow(() -> concurrentInsert);
            return replay(winner, req, maskedPan);
        }

        MDC.put("transactionId", t.getTransactionId());
        try {
            log.info("Transaction créée amountCents={} status={}", t.getAmountCents(), t.getStatus());
        } finally {
            MDC.remove("transactionId");
        }
        return TransactionResponse.from(t);
    }

    private static TransactionResponse replay(Transaction existing, CreateTransactionRequest req, String maskedPan) {
        boolean sameContent = existing.getAmountCents() == req.amountCents()
                && existing.getCurrency().equals(req.currency())
                && existing.getMaskedPan().equals(maskedPan);
        if (!sameContent) {
            throw new IdempotencyConflictException(req.merchantId(), req.orderReference());
        }
        return TransactionResponse.from(existing);
    }
}
