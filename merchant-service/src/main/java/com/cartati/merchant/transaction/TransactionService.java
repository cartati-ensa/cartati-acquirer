package com.cartati.merchant.transaction;

import com.cartati.merchant.client.SwitchClient;
import com.cartati.merchant.client.dto.SwitchRequest;
import com.cartati.merchant.client.dto.SwitchResponse;
import com.cartati.merchant.masking.PanMasker;
import com.cartati.merchant.money.Money;
import com.cartati.merchant.transaction.dto.CreateTransactionRequest;
import com.cartati.merchant.transaction.dto.TransactionResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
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

    /** Où le client paie : canal et terminal du contrat A→B. */
    private record SalesPoint(String channel, String terminalId) {
    }

    private static final SalesPoint ONLINE = new SalesPoint("ECOMMERCE", "WEB-01");
    private static final SalesPoint TERMINAL = new SalesPoint("POS", "TPE-01");

    private final TransactionRepository repository;
    private final SwitchClient switchClient;
    private Clock clock = Clock.systemUTC();

    public TransactionService(TransactionRepository repository, SwitchClient switchClient) {
        this.repository = repository;
        this.switchClient = switchClient;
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

    private TransactionResponse create(CreateTransactionRequest req, SalesPoint point) {
        String maskedPan = PanMasker.mask(req.cardNumber());

        Optional<Transaction> existing =
                repository.findByMerchantIdAndOrderReference(req.merchantId(), req.orderReference());
        if (existing.isPresent()) {
            return replay(existing.get(), req, maskedPan);
        }

        Transaction t = new Transaction(req.merchantId(), req.orderReference(),
                Money.fromCents(req.amountCents()), req.currency(), maskedPan);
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

        // Appel switch hors @Transactional ; la décision est appliquée sur une relecture fraîche.
        Transaction decided = callSwitch(t, req, point);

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
                log.info("Transaction capturée amountCents={}", cents);
                return TransactionResponse.from(fresh);
            } catch (ObjectOptimisticLockingFailureException concurrent) {
                log.warn("Conflit optimiste à la capture (tentative {}/{}), relecture", attempt, MAX_APPLY_ATTEMPTS);
            }
        }
        return TransactionResponse.from(repository.findById(transactionId)
                .orElseThrow(() -> new TransactionNotFoundException(transactionId)));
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
    private Transaction callSwitch(Transaction t, CreateTransactionRequest req, SalesPoint point) {
        SwitchRequest switchReq = new SwitchRequest(
                t.getTransactionId(),
                t.getAmountCents(),
                t.getCurrency(),
                point.channel(),
                new SwitchRequest.CardData(
                        req.cardNumber().replaceAll("\\s", ""),
                        req.expiryMonth(), req.expiryYear(), req.cvv()),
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
            t.applyDecision(next, declineCode, resp.otpRequired(), resp.authorizationCode(),
                    resp.otpExpiresAt(), resp.message());
            try {
                repository.saveAndFlush(t);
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
