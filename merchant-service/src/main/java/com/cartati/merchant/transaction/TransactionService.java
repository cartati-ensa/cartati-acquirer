package com.cartati.merchant.transaction;

import com.cartati.merchant.client.SwitchClient;
import com.cartati.merchant.client.dto.SwitchRequest;
import com.cartati.merchant.client.dto.SwitchResponse;
import com.cartati.merchant.masking.PanMasker;
import com.cartati.merchant.transaction.dto.CreateTransactionRequest;
import com.cartati.merchant.transaction.dto.TransactionResponse;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Service
public class TransactionService {

    private static final Logger log = LoggerFactory.getLogger(TransactionService.class);

    /** Codes de refus autorisés par le contrat CFL-23. */
    private static final Set<String> VALID_DECLINE_CODES = Set.of(
            "SOLDE_INSUFFISANT", "CARTE_BLOQUEE", "CARTE_EXPIREE",
            "PLAFOND_DEPASSE", "OTP_INVALIDE", "SUSPICION_FRAUDE", "BANQUE_INDISPONIBLE");

    private final TransactionRepository repository;
    private final SwitchClient switchClient;

    public TransactionService(TransactionRepository repository, SwitchClient switchClient) {
        this.repository = repository;
        this.switchClient = switchClient;
    }

    /**
     * Idempotence sur (merchantId, orderReference) :
     * - même commande, même contenu → transaction existante renvoyée sans appel switch ;
     * - même commande, contenu différent → 409 IDEMPOTENCY_CONFLICT ;
     * - deux demandes simultanées → contrainte unique en base départage.
     * Pas de @Transactional : chaque appel repository a sa propre transaction courte.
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

        // Appel switch hors @Transactional
        callSwitch(t, req);

        return TransactionResponse.from(t);
    }

    /**
     * Appel au switch (hors transaction Spring).
     * En cas de timeout/erreur réseau/réponse invalide : transaction reste EN_ATTENTE.
     */
    void callSwitch(Transaction t, CreateTransactionRequest req) {
        SwitchRequest switchReq = new SwitchRequest(
                t.getTransactionId(),
                t.getAmountCents(),
                t.getCurrency(),
                "ECOMMERCE",
                new SwitchRequest.CardData(
                        req.cardNumber(),
                        0, 0, null),   // expiryMonth/Year/cvv à compléter quand le DTO les expose
                new SwitchRequest.MerchantData(
                        t.getMerchantId(), "", "WEB-01", null, "MA"),
                Instant.now());

        MDC.put("transactionId", t.getTransactionId());
        try {
            SwitchResponse resp = switchClient.authorize(switchReq);

            // Vérification que la réponse concerne bien cette transaction
            if (!t.getTransactionId().equals(resp.transactionId())) {
                log.warn("transactionId incohérent dans la réponse switch : attendu={} reçu={}",
                        t.getTransactionId(), resp.transactionId());
                return; // transaction reste EN_ATTENTE
            }

            // Validation du statut retourné
            TransactionStatus next;
            try {
                next = TransactionStatus.valueOf(resp.status());
            } catch (IllegalArgumentException e) {
                log.warn("Statut inconnu retourné par le switch : {}", resp.status());
                return; // transaction reste EN_ATTENTE
            }

            // Validation du declineCode si présent
            String declineCode = resp.declineCode();
            if (declineCode != null && !VALID_DECLINE_CODES.contains(declineCode)) {
                log.warn("declineCode inconnu retourné par le switch : {}", declineCode);
                declineCode = null;
            }

            t.changeStatus(next, declineCode);
            repository.save(t);
            log.info("Switch répondu status={} declineCode={}", next, declineCode);

        } catch (Exception e) {
            // Timeout ou erreur réseau : transaction reste EN_ATTENTE, jamais AUTORISEE par défaut
            log.warn("Switch injoignable pour transactionId={} : {}", t.getTransactionId(), e.getMessage());
            throw new SwitchCallException(t.getTransactionId(), e);
        } finally {
            MDC.remove("transactionId");
        }
    }

    private static TransactionResponse replay(Transaction existing, CreateTransactionRequest req, String maskedPan) {
        boolean sameContent = existing.getAmountCents() == req.amountCents()
                && existing.getCurrency().equals(req.currency())
                && existing.getMaskedPan().equals(maskedPan);
        if (!sameContent) {
            throw new IdempotencyConflictException(req.merchantId(), req.orderReference());
        }
        // Transaction déjà finale : on ne renvoie pas au switch
        return TransactionResponse.from(existing);
    }
}
