package com.cartati.merchant.transaction;

import com.cartati.merchant.client.SwitchClient;
import com.cartati.merchant.client.dto.SwitchRequest;
import com.cartati.merchant.client.dto.SwitchResponse;
import com.cartati.merchant.masking.PanMasker;
import com.cartati.merchant.money.Money;
import com.cartati.merchant.transaction.dto.CreateTransactionRequest;
import com.cartati.merchant.transaction.dto.TransactionResponse;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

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
        return create(req, null);
    }

    /** customerId : compte client de la boutique connecté, ou null (paiement sans compte). */
    public TransactionResponse create(CreateTransactionRequest req, UUID customerId) {
        String maskedPan = PanMasker.mask(req.cardNumber());

        Optional<Transaction> existing =
                repository.findByMerchantIdAndOrderReference(req.merchantId(), req.orderReference());
        if (existing.isPresent()) {
            return replay(existing.get(), req, maskedPan);
        }

        Transaction t = new Transaction(req.merchantId(), req.orderReference(),
                Money.fromCents(req.amountCents()), req.currency(), maskedPan, customerId);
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

    /** Paiements d'un client de la boutique (page « Mes commandes »). */
    public List<TransactionResponse> findByCustomer(UUID customerId) {
        return repository.findByCustomerIdOrderByCreatedAtDesc(customerId).stream()
                .map(TransactionResponse::from)
                .toList();
    }

    /** État courant d'une transaction (interrogé par la boutique après un délai ou un OTP). */
    public TransactionResponse findById(String transactionId) {
        return repository.findById(transactionId)
                .map(TransactionResponse::from)
                .orElseThrow(() -> new TransactionNotFoundException(transactionId));
    }

    /**
     * Transmet l'OTP saisi par le porteur au switch (contrat A→B : POST /api/v1/authorizations/{id}/otp).
     * Seulement si la transaction est EN_ATTENTE et qu'un OTP a été demandé. L'OTP n'est jamais journalisé.
     */
    public TransactionResponse submitOtp(String transactionId, String otp) {
        Transaction t = repository.findById(transactionId)
                .orElseThrow(() -> new TransactionNotFoundException(transactionId));
        if (t.getStatus() != TransactionStatus.EN_ATTENTE || !t.isOtpRequired()) {
            throw new InvalidTransactionStateException(
                    "Aucun OTP attendu pour la transaction " + transactionId);
        }
        MDC.put("transactionId", transactionId);
        try {
            SwitchResponse resp = switchClient.submitOtp(transactionId, otp);
            applyResponse(t, resp);
        } catch (RestClientException e) {
            log.warn("Switch injoignable pour l'OTP : {}", e.getClass().getSimpleName());
            throw new SwitchCallException(transactionId, e);
        } finally {
            MDC.remove("transactionId");
        }
        return TransactionResponse.from(t);
    }

    /**
     * Appel au switch (hors transaction Spring).
     * Timeout ou erreur réseau : la transaction reste EN_ATTENTE, jamais AUTORISEE par défaut.
     */
    void callSwitch(Transaction t, CreateTransactionRequest req) {
        SwitchRequest switchReq = new SwitchRequest(
                t.getTransactionId(),
                t.getAmountCents(),
                t.getCurrency(),
                "ECOMMERCE",
                new SwitchRequest.CardData(
                        req.cardNumber().replaceAll("\\s", ""),
                        req.expiryMonth(), req.expiryYear(), req.cvv()),
                new SwitchRequest.MerchantData(
                        t.getMerchantId(), "", "WEB-01", null, "MA"),
                Instant.now());

        MDC.put("transactionId", t.getTransactionId());
        try {
            SwitchResponse resp = switchClient.authorize(switchReq);
            applyResponse(t, resp);
        } catch (RestClientException e) {
            log.warn("Switch injoignable : {}", e.getClass().getSimpleName());
            throw new SwitchCallException(t.getTransactionId(), e);
        } finally {
            MDC.remove("transactionId");
        }
    }

    /** Contrôle la réponse du switch puis l'applique à la transaction. Une réponse incohérente est ignorée. */
    private void applyResponse(Transaction t, SwitchResponse resp) {
        if (resp == null || !t.getTransactionId().equals(resp.transactionId())) {
            log.warn("Réponse switch ignorée : transactionId incohérent");
            return; // transaction inchangée
        }

        TransactionStatus next;
        try {
            next = TransactionStatus.valueOf(resp.status());
        } catch (IllegalArgumentException | NullPointerException e) {
            log.warn("Statut inconnu retourné par le switch : {}", resp.status());
            return;
        }

        String declineCode = resp.declineCode();
        if (declineCode != null && !VALID_DECLINE_CODES.contains(declineCode)) {
            log.warn("declineCode inconnu retourné par le switch : {}", declineCode);
            declineCode = null;
        }

        // Le switch renvoie le montant (contrat A→B) : s'il diffère, la réponse ne concerne pas ce paiement
        if (resp.amount() > 0 && !Money.same(Money.fromCents(resp.amount()), t.getAmount())) {
            log.warn("Réponse switch ignorée : montant différent de la transaction");
            return;
        }

        if (next != t.getStatus() && !t.getStatus().canTransitionTo(next)) {
            log.warn("Transition refusée {} -> {} : réponse switch ignorée", t.getStatus(), next);
            return;
        }

        t.applyDecision(next, declineCode, resp.otpRequired(), resp.authorizationCode());
        repository.save(t);
        log.info("Switch répondu status={} declineCode={} otpRequired={}", next, declineCode, t.isOtpRequired());
    }

    private static TransactionResponse replay(Transaction existing, CreateTransactionRequest req, String maskedPan) {
        boolean sameContent = Money.same(existing.getAmount(), Money.fromCents(req.amountCents()))
                && existing.getCurrency().equals(req.currency())
                && existing.getMaskedPan().equals(maskedPan);
        if (!sameContent) {
            throw new IdempotencyConflictException(req.merchantId(), req.orderReference());
        }
        // Transaction déjà finale : on ne renvoie pas au switch
        return TransactionResponse.from(existing);
    }
}
