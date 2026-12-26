package com.cartati.merchant.transaction;

import com.cartati.merchant.client.CancelReason;
import com.cartati.merchant.client.SwitchClient;
import com.cartati.merchant.client.dto.SwitchRefundResponse;
import com.cartati.merchant.client.dto.SwitchRequest;
import com.cartati.merchant.client.dto.SwitchResponse;
import com.cartati.merchant.masking.PanMasker;
import com.cartati.merchant.metrics.PaymentMetrics;
import com.cartati.merchant.money.Money;
import com.cartati.merchant.transaction.dto.CreateTransactionRequest;
import com.cartati.merchant.transaction.dto.TransactionResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

@Service
public class TransactionService {

    private static final Logger log = LoggerFactory.getLogger(TransactionService.class);

    /** CFL-48 : reprises bornées sur conflit optimiste à l'application d'une réponse (sans rappel réseau). */
    private static final int MAX_APPLY_ATTEMPTS = 3;

    /** Codes de refus autorisés par le contrat CFL-23. */
    private static final Set<String> VALID_DECLINE_CODES = Set.of(
            "SOLDE_INSUFFISANT", "CARTE_BLOQUEE", "CARTE_EXPIREE",
            "PLAFOND_DEPASSE", "OTP_INVALIDE", "SUSPICION_FRAUDE", "BANQUE_INDISPONIBLE");

    /**
     * Délai après lequel une transaction EN_ATTENTE que l'émetteur déclare inconnue (404 relayé par le
     * switch) est refusée : l'autorisation n'a jamais été enregistrée côté C (ex. erreur émetteur
     * pendant le traitement), elle ne pourra donc jamais aboutir. Le délai évite de conclure trop tôt
     * pendant que la demande est encore en cours de traitement.
     */
    static final Duration UNKNOWN_AT_ISSUER_GRACE = Duration.ofSeconds(60);

    /** CFL-58, contrat A→B : A attend 8 s la réponse, puis relit l'état toutes les 2 s, 5 fois, puis annule. */
    static final Duration ANSWER_TIMEOUT = Duration.ofSeconds(8);
    static final Duration CANCEL_AFTER = ANSWER_TIMEOUT.plusSeconds(5 * 2);

    /** Où le client paie : canal et terminal du contrat A→B. */
    private record SalesPoint(String channel, String terminalId) {
    }

    private static final SalesPoint ONLINE = new SalesPoint("ECOMMERCE", "WEB-01");
    private static final SalesPoint TERMINAL = new SalesPoint("POS", "TPE-01");
    private static final SalesPoint TERMINAL_QR = new SalesPoint("MOBILE_WALLET", "TPE-01");

    /** Ce qui identifie une commande ; maskedPan vaut {@link Transaction#PHONE} pour un paiement par QR code. */
    private record Order(String merchantId, String orderReference, long amountCents, String currency,
                         String maskedPan) {
    }

    /** Moyen de paiement transmis au switch, jamais conservé : une carte ou un QR code. */
    private record Means(SwitchRequest.CardData card, SwitchRequest.WalletData wallet) {
        @Override
        public String toString() {
            return "Means[redacted]";
        }
    }

    private final TransactionRepository repository;
    private final SwitchClient switchClient;
    private final PaymentMetrics metrics;
    private Clock clock = Clock.systemUTC();

    public TransactionService(TransactionRepository repository, SwitchClient switchClient, PaymentMetrics metrics) {
        this.repository = repository;
        this.switchClient = switchClient;
        this.metrics = metrics;
    }

    /** Tests uniquement : horloge contrôlée. */
    void setClock(Clock clock) {
        this.clock = clock;
    }

    /**
     * Idempotence sur (merchantId, orderReference) :
     * - même commande, même contenu → transaction existante renvoyée sans appel switch ;
     * - même commande, contenu différent → 409 IDEMPOTENCY_CONFLICT ;
     * - deux demandes simultanées → contrainte unique en base départage.
     * Pas de @Transactional : chaque appel repository a sa propre transaction courte.
     */
    public TransactionResponse create(CreateTransactionRequest req) {
        return create(req, ONLINE);
    }

    /**
     * CFL-37 : même paiement, mais carte présente au terminal (canal POS). Appelé seulement pour un commerçant
     * authentifié (MerchantSpaceService) : la banque ne demande ni CVV ni code sur ce canal.
     */
    public TransactionResponse createAtTerminal(CreateTransactionRequest req) {
        return create(req, TERMINAL);
    }

    /**
     * CFL-37 : le client montre le QR code de son téléphone. A transmet le token et le cryptogramme sans les
     * garder ; c'est token-service, derrière le switch, qui refuse un QR déjà utilisé ou expiré.
     */
    public TransactionResponse createByPhone(String merchantId, String orderReference, long amountCents,
                                             String token, String cryptogram) {
        return pay(new Order(merchantId, orderReference, amountCents, "MAD", Transaction.PHONE), TERMINAL_QR,
                new Means(null, new SwitchRequest.WalletData(token, cryptogram)));
    }

    private TransactionResponse create(CreateTransactionRequest req, SalesPoint point) {
        return pay(new Order(req.merchantId(), req.orderReference(), req.amountCents(), req.currency(),
                        PanMasker.mask(req.cardNumber())), point,
                new Means(new SwitchRequest.CardData(req.cardNumber().replaceAll("\\s", ""),
                        req.expiryMonth(), req.expiryYear(), req.cvv()), null));
    }

    private TransactionResponse pay(Order req, SalesPoint point, Means means) {
        Optional<Transaction> existing =
                repository.findByMerchantIdAndOrderReference(req.merchantId(), req.orderReference());
        if (existing.isPresent()) {
            return replay(existing.get(), req);
        }

        Transaction t = new Transaction(req.merchantId(), req.orderReference(),
                Money.fromCents(req.amountCents()), req.currency(), req.maskedPan());
        try {
            repository.saveAndFlush(t);
            metrics.recordPaymentCreated();
        } catch (DataIntegrityViolationException concurrentInsert) {
            Transaction winner = repository
                    .findByMerchantIdAndOrderReference(req.merchantId(), req.orderReference())
                    .orElseThrow(() -> concurrentInsert);
            return replay(winner, req);
        }

        MDC.put("transactionId", t.getTransactionId());
        try {
            log.info("Transaction créée amountCents={} status={}", t.getAmountCents(), t.getStatus());
        } finally {
            MDC.remove("transactionId");
        }

        // Appel switch hors @Transactional ; la décision est appliquée sur une relecture fraîche.
        Transaction decided = callSwitch(t, point, means);

        return TransactionResponse.from(decided);
    }

    /** État courant d'une transaction (interrogé par la boutique après un délai ou un OTP). */
    public TransactionResponse findById(String transactionId) {
        return repository.findById(transactionId)
                .map(TransactionResponse::from)
                .orElseThrow(() -> new TransactionNotFoundException(transactionId));
    }

    /**
     * CFL-48 : état rafraîchi. Si la transaction est encore EN_ATTENTE côté A, interroge l'émetteur via
     * le switch (lecture d'état A→B→C) afin de refléter une décision prise sans action du porteur
     * (notamment l'expiration d'un OTP jamais soumis). Un switch injoignable laisse l'état local inchangé.
     */
    public TransactionResponse getState(String transactionId) {
        Transaction t = repository.findById(transactionId)
                .orElseThrow(() -> new TransactionNotFoundException(transactionId));
        if (t.getStatus() == TransactionStatus.EN_ATTENTE) {
            MDC.put("transactionId", transactionId);
            try {
                SwitchResponse resp = switchClient.getState(transactionId); // réseau hors transaction
                return TransactionResponse.from(applyDecision(transactionId, resp));
            } catch (HttpClientErrorException.NotFound unknown) {
                if (t.getCreatedAt() != null && Duration.between(t.getCreatedAt(), clock.instant()).compareTo(UNKNOWN_AT_ISSUER_GRACE) >= 0) {
                    log.warn("Transaction inconnue de l'émetteur après {} s : refusée (BANQUE_INDISPONIBLE)",
                            UNKNOWN_AT_ISSUER_GRACE.toSeconds());
                    return TransactionResponse.from(applyDecision(transactionId, unknownAtIssuer(transactionId)));
                }
                log.warn("Transaction pas encore connue de l'émetteur (lecture d'état 404) : état inchangé");
            } catch (RestClientException e) {
                log.warn("Switch injoignable pour la lecture d'état : {}", e.getClass().getSimpleName());
            } finally {
                MDC.remove("transactionId");
            }
        }
        return TransactionResponse.from(t);
    }

    /**
     * CFL-70 : capture d'une transaction autorisée (AUTORISEE → CAPTUREE), sur décision du commerçant.
     * <ul>
     *   <li>déjà CAPTUREE → état renvoyé tel quel, sans rappel du switch (jamais de double débit) ;</li>
     *   <li>autre statut que AUTORISEE → 409 ;</li>
     *   <li>montant absent → montant autorisé complet ; sinon entre 1 et le montant autorisé (contrat A→B) ;</li>
     *   <li>switch injoignable ou en erreur → la transaction reste AUTORISEE et peut être recapturée.</li>
     * </ul>
     * Appel réseau hors transaction ; application de la réponse sur une relecture fraîche, reprise bornée
     * en cas de conflit optimiste (sans nouvel appel réseau).
     */
    public TransactionResponse capture(String transactionId, Long amountCents) {
        Transaction t = repository.findById(transactionId)
                .orElseThrow(() -> new TransactionNotFoundException(transactionId));
        if (t.getStatus() == TransactionStatus.CAPTUREE) {
            return TransactionResponse.from(t);
        }
        if (t.getStatus() != TransactionStatus.AUTORISEE) {
            throw new InvalidTransactionStateException(
                    "Seule une transaction autorisée peut être capturée (statut actuel : " + t.getStatus() + ")");
        }
        long cents = amountCents == null ? t.getAmountCents() : amountCents;
        if (cents <= 0 || cents > t.getAmountCents()) {
            throw new InvalidCaptureAmountException(cents, t.getAmountCents());
        }

        SwitchResponse resp;
        MDC.put("transactionId", transactionId);
        try {
            resp = switchClient.capture(transactionId, cents); // réseau hors transaction
        } catch (HttpClientErrorException.Conflict refused) {
            throw new InvalidTransactionStateException("La banque refuse la capture de la transaction " + transactionId);
        } catch (RestClientException e) {
            log.warn("Switch injoignable pour la capture : {}", e.getClass().getSimpleName());
            throw new SwitchCallException(transactionId, e);
        } finally {
            MDC.remove("transactionId");
        }

        if (resp == null || !transactionId.equals(resp.transactionId())
                || !TransactionStatus.CAPTUREE.name().equals(resp.status())) {
            log.warn("Capture non confirmée par le switch : statut {}", resp == null ? null : resp.status());
            return TransactionResponse.from(repository.findById(transactionId)
                    .orElseThrow(() -> new TransactionNotFoundException(transactionId)));
        }
        for (int attempt = 1; attempt <= MAX_APPLY_ATTEMPTS; attempt++) {
            Transaction fresh = repository.findById(transactionId)
                    .orElseThrow(() -> new TransactionNotFoundException(transactionId));
            if (fresh.getStatus() != TransactionStatus.AUTORISEE) {
                return TransactionResponse.from(fresh); // déjà capturée (ou modifiée) entre-temps
            }
            fresh.markCaptured(Money.fromCents(cents));
            try {
                repository.saveAndFlush(fresh);
                metrics.recordStatusTransition(TransactionStatus.AUTORISEE, fresh.getStatus());
                log.info("Transaction capturée amountCents={}", cents);
                return TransactionResponse.from(fresh);
            } catch (ObjectOptimisticLockingFailureException concurrent) {
                log.warn("Conflit optimiste à la capture (tentative {}/{}), relecture", attempt, MAX_APPLY_ATTEMPTS);
            }
        }
        return TransactionResponse.from(repository.findById(transactionId)
                .orElseThrow(() -> new TransactionNotFoundException(transactionId)));
    }

    /**
     * CFL-58 : annulation par le commerçant, avant capture (EN_ATTENTE ou AUTORISEE → ANNULEE).
     * Déjà ANNULEE → état renvoyé sans rappel du switch. Capturée → 409, il faut rembourser.
     */
    public TransactionResponse cancel(String transactionId) {
        Transaction t = load(transactionId);
        if (t.getStatus() == TransactionStatus.ANNULEE) {
            return TransactionResponse.from(t);
        }
        if (!t.getStatus().canTransitionTo(TransactionStatus.ANNULEE)) {
            throw new InvalidTransactionStateException(
                    "Seule une transaction non capturée peut être annulée (statut actuel : " + t.getStatus() + ")");
        }
        return sendCancel(transactionId, CancelReason.MERCHANT_CANCEL);
    }

    /** CFL-58 : paiements dont la réponse du switch n'est jamais arrivée (voir UnansweredPaymentJob). */
    public List<String> findUnanswered() {
        return repository.findTop50ByStatusAndOtpRequiredFalseAndCreatedAtBeforeOrderByCreatedAtAsc(
                        TransactionStatus.EN_ATTENTE, clock.instant().minus(ANSWER_TIMEOUT))
                .stream().map(Transaction::getTransactionId).toList();
    }

    /**
     * CFL-58 : relit l'état du paiement ; s'il reste inconnu après {@link #CANCEL_AFTER}, demande
     * l'annulation (ACQUIRER_TIMEOUT). Un paiement qui attend l'OTP du client n'est pas « inconnu ».
     */
    public void resolveUnanswered(String transactionId) {
        TransactionResponse state = getState(transactionId);
        boolean unknown = state.status() == TransactionStatus.EN_ATTENTE && !state.otpRequired();
        if (unknown && !clock.instant().isBefore(state.createdAt().plus(CANCEL_AFTER))) {
            log.warn("Paiement sans réponse transactionId={} : annulation demandée au switch", transactionId);
            sendCancel(transactionId, CancelReason.ACQUIRER_TIMEOUT);
        }
    }

    /** Appel réseau hors transaction ; switch injoignable → état inchangé, l'annulation peut être renvoyée. */
    private TransactionResponse sendCancel(String transactionId, CancelReason reason) {
        MDC.put("transactionId", transactionId);
        try {
            return TransactionResponse.from(
                    applyDecision(transactionId, switchClient.cancel(transactionId, reason)));
        } catch (HttpClientErrorException.Conflict refused) {
            log.warn("Annulation refusée par la banque (409) : relecture de l'état");
            return stateAfterCancelConflict(transactionId);
        } catch (HttpClientErrorException.NotFound unknown) {
            // Jamais reçue par le switch : getState la refuse après UNKNOWN_AT_ISSUER_GRACE.
            return getState(transactionId);
        } catch (RestClientException e) {
            log.warn("Switch injoignable pour l'annulation : {}", e.getClass().getSimpleName());
            throw new SwitchCallException(transactionId, e);
        } finally {
            MDC.remove("transactionId");
        }
    }

    /**
     * 409 à l'annulation : la banque a peut-être déjà annulé ou refusé le paiement, on relit avant d'annoncer
     * une erreur. Un état CAPTUREE n'est pas recopié : la lecture ne donne pas le montant capturé, dont les
     * remboursements dépendent. Relancer la capture (idempotente) remet A à jour.
     */
    private TransactionResponse stateAfterCancelConflict(String transactionId) {
        SwitchResponse actual;
        try {
            actual = switchClient.getState(transactionId);
        } catch (RestClientException e) {
            throw new SwitchCallException(transactionId, e);
        }
        if (actual != null && !TransactionStatus.CAPTUREE.name().equals(actual.status())) {
            Transaction t = applyDecision(transactionId, actual);
            if (t.getStatus() == TransactionStatus.ANNULEE || t.getStatus() == TransactionStatus.REFUSEE) {
                return TransactionResponse.from(t);
            }
        }
        throw new InvalidTransactionStateException("La banque refuse l'annulation de la transaction " + transactionId
                + " (état chez elle : " + (actual == null ? "inconnu" : actual.status()) + ")");
    }

    /**
     * CFL-58 : remboursement total ou partiel d'une transaction CAPTUREE, cumul ≤ montant capturé.
     * <ol>
     *   <li>le remboursement est enregistré « en cours » avant l'appel ;</li>
     *   <li>accepté → cumul mis à jour, REMBOURSEE si tout est remboursé ; refusé (4xx) → abandonné, 409 ;</li>
     *   <li>sans réponse → il reste en cours : seul le même refundId peut être renvoyé, et la banque ne le
     *       crédite qu'une fois.</li>
     * </ol>
     */
    public TransactionResponse refund(String transactionId, String refundId, long amountCents) {
        Transaction t = openRefund(transactionId, refundId, amountCents);
        if (refundId.equals(t.getLastRefundId())) {
            return TransactionResponse.from(t); // déjà accepté : la réponse précédente s'était perdue
        }

        SwitchRefundResponse resp;
        MDC.put("transactionId", transactionId);
        try {
            resp = switchClient.refund(transactionId, refundId, amountCents); // réseau hors transaction
        } catch (HttpClientErrorException refused) {
            log.warn("Remboursement refusé par la banque : HTTP {}", refused.getStatusCode().value());
            update(transactionId, fresh -> fresh.dropRefund(refundId));
            throw new InvalidTransactionStateException(
                    "La banque refuse le remboursement de la transaction " + transactionId);
        } catch (RestClientException e) {
            log.warn("Switch injoignable pour le remboursement : {}", e.getClass().getSimpleName());
            throw new SwitchCallException(transactionId, e);
        } finally {
            MDC.remove("transactionId");
        }

        if (resp == null || !transactionId.equals(resp.transactionId()) || !refundId.equals(resp.refundId())) {
            throw new SwitchCallException(transactionId, null); // réponse incohérente : issue inconnue
        }
        if (!"ACCEPTE".equals(resp.refundStatus())) {
            update(transactionId, fresh -> fresh.dropRefund(refundId));
            throw new InvalidTransactionStateException(
                    "La banque refuse le remboursement de la transaction " + transactionId);
        }
        Transaction refunded = update(transactionId,
                fresh -> fresh.confirmRefund(refundId, Money.fromCents(resp.refundedAmount())));
        log.info("Remboursement accepté transactionId={} amountCents={} cumulCents={} status={}",
                transactionId, amountCents, resp.refundedAmount(), refunded.getStatus());
        return TransactionResponse.from(refunded);
    }

    /** Contrôle la demande sur un état relu et l'enregistre « en cours » ; @Version départage deux demandes simultanées. */
    private Transaction openRefund(String transactionId, String refundId, long amountCents) {
        return update(transactionId, t -> {
            if (refundId.equals(t.getLastRefundId())) {
                return;
            }
            if (t.getStatus() != TransactionStatus.CAPTUREE) {
                throw new InvalidTransactionStateException(
                        "Seule une transaction capturée peut être remboursée (statut actuel : " + t.getStatus() + ")");
            }
            if (t.getPendingRefundId() != null) {
                boolean sameRefund = refundId.equals(t.getPendingRefundId())
                        && Money.same(t.getPendingRefundAmount(), Money.fromCents(amountCents));
                if (!sameRefund) {
                    throw new InvalidTransactionStateException(
                            "Un remboursement de cette transaction attend encore la réponse de la banque");
                }
                return;
            }
            if (amountCents <= 0 || amountCents > t.getRefundableCents()) {
                throw new InvalidRefundAmountException(amountCents, t.getRefundableCents());
            }
            t.openRefund(refundId, Money.fromCents(amountCents));
        });
    }

    /** Modifie une relecture fraîche ; en cas de conflit optimiste, relit et recommence (sans appel réseau). */
    private Transaction update(String transactionId, Consumer<Transaction> change) {
        ObjectOptimisticLockingFailureException last = null;
        for (int attempt = 1; attempt <= MAX_APPLY_ATTEMPTS; attempt++) {
            Transaction t = load(transactionId);
            TransactionStatus previousStatus = t.getStatus();
            change.accept(t);
            try {
                repository.saveAndFlush(t);
                metrics.recordStatusTransition(previousStatus, t.getStatus());
                return t;
            } catch (ObjectOptimisticLockingFailureException concurrent) {
                last = concurrent;
                log.warn("Conflit optimiste transactionId={} (tentative {}/{}), relecture",
                        transactionId, attempt, MAX_APPLY_ATTEMPTS);
            }
        }
        throw last;
    }

    private Transaction load(String transactionId) {
        return repository.findById(transactionId)
                .orElseThrow(() -> new TransactionNotFoundException(transactionId));
    }

    /** Décision locale : l'émetteur n'a aucune trace de la transaction, elle est refusée sans débit. */
    private SwitchResponse unknownAtIssuer(String transactionId) {
        return new SwitchResponse(transactionId, TransactionStatus.REFUSEE.name(), "BANQUE_INDISPONIBLE", null,
                false, null, "Transaction inconnue de la banque émettrice", null, 0L, null, clock.instant());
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
            SwitchResponse resp = switchClient.submitOtp(transactionId, otp); // réseau hors transaction
            return TransactionResponse.from(applyDecision(transactionId, resp));
        } catch (HttpClientErrorException.Conflict alreadyDecided) {
            // La banque a répondu : le paiement est déjà décidé (ex. double envoi). On affiche son état réel
            // au lieu d'annoncer à tort une banque injoignable.
            log.warn("OTP refusé par la banque (409) : relecture de l'état");
            return getState(transactionId);
        } catch (RestClientException e) {
            log.warn("Switch injoignable pour l'OTP : {}", e.getClass().getSimpleName());
            throw new SwitchCallException(transactionId, e);
        } finally {
            MDC.remove("transactionId");
        }
    }

    /**
     * Appel au switch (hors transaction Spring).
     * Timeout ou erreur réseau : la transaction reste EN_ATTENTE, jamais AUTORISEE par défaut.
     */
    private Transaction callSwitch(Transaction t, SalesPoint point, Means means) {
        SwitchRequest switchReq = new SwitchRequest(
                t.getTransactionId(),
                t.getAmountCents(),
                t.getCurrency(),
                point.channel(),
                means.card(),
                means.wallet(),
                new SwitchRequest.MerchantData(
                        t.getMerchantId(), "", point.terminalId(), null, "MA"),
                Instant.now());

        MDC.put("transactionId", t.getTransactionId());
        try {
            SwitchResponse resp = switchClient.authorize(switchReq); // réseau hors transaction
            return applyDecision(t.getTransactionId(), resp);
        } catch (RestClientException e) {
            log.warn("Switch injoignable : {}", e.getClass().getSimpleName());
            throw new SwitchCallException(t.getTransactionId(), e);
        } finally {
            MDC.remove("transactionId");
        }
    }

    /**
     * Applique la réponse (déjà reçue du réseau) sur une <b>relecture fraîche</b> de la transaction,
     * en transaction courte via {@code saveAndFlush}. Garde-fous :
     * <ul>
     *   <li>réponse incohérente (transactionId, statut inconnu, montant différent) → ignorée ;</li>
     *   <li>transition illégale (ex. rétrograder un état final vers EN_ATTENTE) → ignorée (état final préservé) ;</li>
     *   <li>conflit optimiste concurrent → reprise <b>bornée</b> avec relecture, <b>sans aucun rappel réseau</b>
     *       (on réutilise la même réponse) et sans consommer d'essai OTP supplémentaire.</li>
     * </ul>
     */
    private Transaction applyDecision(String transactionId, SwitchResponse resp) {
        TransactionStatus parsed = null;
        if (resp != null && transactionId.equals(resp.transactionId())) {
            try {
                parsed = TransactionStatus.valueOf(resp.status());
            } catch (IllegalArgumentException | NullPointerException e) {
                log.warn("Statut inconnu retourné par le switch : {}", resp == null ? null : resp.status());
            }
        } else {
            log.warn("Réponse switch ignorée : transactionId incohérent");
        }
        final TransactionStatus next = parsed;
        String code = resp == null ? null : resp.declineCode();
        if (code != null && !VALID_DECLINE_CODES.contains(code)) {
            log.warn("declineCode inconnu retourné par le switch : {}", code);
            code = null;
        }
        final String declineCode = code;

        for (int attempt = 1; attempt <= MAX_APPLY_ATTEMPTS; attempt++) {
            Transaction t = repository.findById(transactionId)
                    .orElseThrow(() -> new TransactionNotFoundException(transactionId));
            if (next == null) {
                return t; // réponse ignorée : état inchangé
            }
            if (resp.amount() > 0 && !Money.same(Money.fromCents(resp.amount()), t.getAmount())) {
                log.warn("Réponse switch ignorée : montant différent de la transaction");
                return t;
            }
            if (next != t.getStatus() && !t.getStatus().canTransitionTo(next)) {
                // ex. réponse EN_ATTENTE tardive après une décision finale : on préserve l'état final
                log.warn("Transition refusée {} -> {} : réponse switch ignorée", t.getStatus(), next);
                return t;
            }
            TransactionStatus previousStatus = t.getStatus();
            t.applyDecision(next, declineCode, resp.otpRequired(), resp.authorizationCode(),
                    resp.otpExpiresAt(), resp.message());
            t.learnCard(resp.maskedPan());
            try {
                repository.saveAndFlush(t);
                metrics.recordStatusTransition(previousStatus, t.getStatus());
                log.info("Switch répondu status={} declineCode={} otpRequired={}", next, declineCode, t.isOtpRequired());
                return t;
            } catch (ObjectOptimisticLockingFailureException concurrent) {
                log.warn("Conflit optimiste à l'application (tentative {}/{}), relecture", attempt, MAX_APPLY_ATTEMPTS);
            }
        }
        // Après reprises bornées : on renvoie l'état courant sans écraser une décision concurrente.
        return repository.findById(transactionId)
                .orElseThrow(() -> new TransactionNotFoundException(transactionId));
    }

    private static TransactionResponse replay(Transaction existing, Order req) {
        boolean sameContent = Money.same(existing.getAmount(), Money.fromCents(req.amountCents()))
                && existing.getCurrency().equals(req.currency())
                // Au téléphone, la carte a pu être complétée par la banque entre les deux demandes
                && (Transaction.PHONE.equals(req.maskedPan()) || existing.getMaskedPan().equals(req.maskedPan()));
        if (!sameContent) {
            throw new IdempotencyConflictException(req.merchantId(), req.orderReference());
        }
        // Transaction déjà finale : on ne renvoie pas au switch
        return TransactionResponse.from(existing);
    }
}
