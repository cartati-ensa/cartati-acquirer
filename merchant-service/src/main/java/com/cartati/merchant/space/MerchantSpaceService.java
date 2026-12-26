package com.cartati.merchant.space;

import com.cartati.merchant.transaction.dto.CreateTransactionRequest;
import com.cartati.merchant.transaction.Transaction;
import com.cartati.merchant.transaction.TransactionNotFoundException;
import com.cartati.merchant.transaction.TransactionRepository;
import com.cartati.merchant.transaction.TransactionService;
import com.cartati.merchant.transaction.TransactionStatus;
import com.cartati.merchant.transaction.dto.TransactionResponse;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * CFL-57 : espace commerçant. L'identité (X-User-Id, X-User-Role) est injectée par la Gateway à partir
 * du JWT vérifié ; elle n'est jamais prise du client.
 */
@Service
public class MerchantSpaceService {

    private static final Logger log = LoggerFactory.getLogger(MerchantSpaceService.class);

    static final String ROLE_MERCHANT = "MERCHANT";
    static final String ROLE_ADMIN = "ADMIN";
    static final int MAX_PAGE_SIZE = 100;

    private final MerchantUserRepository merchantUsers;
    private final TransactionRepository transactions;
    private final TransactionService transactionService;

    public MerchantSpaceService(MerchantUserRepository merchantUsers, TransactionRepository transactions,
                                TransactionService transactionService) {
        this.merchantUsers = merchantUsers;
        this.transactions = transactions;
        this.transactionService = transactionService;
    }

    /**
     * Transactions du commerçant de l'appelant, les plus récentes d'abord. Dates en UTC, bornes incluses
     * (from = début du jour, to = fin du jour).
     */
    @Transactional(readOnly = true)
    public TransactionPage list(UUID userId, String role, TransactionStatus status,
                                LocalDate from, LocalDate to, int page, int size) {
        String merchantId = merchantOf(userId, role);

        Specification<Transaction> spec = (root, query, cb) -> cb.equal(root.get("merchantId"), merchantId);
        if (status != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("status"), status));
        }
        if (from != null) {
            spec = spec.and((root, query, cb) ->
                    cb.greaterThanOrEqualTo(root.get("createdAt"), from.atStartOfDay().toInstant(ZoneOffset.UTC)));
        }
        if (to != null) {
            spec = spec.and((root, query, cb) ->
                    cb.lessThan(root.get("createdAt"), to.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC)));
        }
        PageRequest request = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE),
                Sort.by(Sort.Direction.DESC, "createdAt"));
        return TransactionPage.from(transactions.findAll(spec, request).map(TransactionResponse::from));
    }

    /** CFL-59 : relevé du jour demandé (aujourd'hui par défaut), même découpage en jours UTC que la liste. */
    @Transactional(readOnly = true)
    public DailyStatement dailyStatement(UUID userId, String role, LocalDate date) {
        String merchantId = merchantOf(userId, role);
        LocalDate day = date == null ? LocalDate.now(ZoneOffset.UTC) : date;
        return DailyStatement.of(merchantId, day, transactions.totalsByStatus(merchantId,
                day.atStartOfDay().toInstant(ZoneOffset.UTC),
                day.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC)));
    }

    /**
     * CFL-70 : capture d'une transaction du commerçant de l'appelant. Une transaction d'un autre
     * commerçant est traitée comme inexistante (404), pour ne rien révéler. Pas de transaction Spring
     * ici : l'appel au switch ne doit pas tenir de connexion ni de verrou en base.
     */
    public TransactionResponse capture(UUID userId, String role, String transactionId, Long amountCents) {
        requireOwned(userId, role, transactionId);
        return transactionService.capture(transactionId, amountCents);
    }

    /** CFL-58 : annulation avant capture, mêmes règles d'accès que la capture. */
    public TransactionResponse cancel(UUID userId, String role, String transactionId) {
        requireOwned(userId, role, transactionId);
        return transactionService.cancel(transactionId);
    }

    /** CFL-58 : remboursement après capture, mêmes règles d'accès que la capture. */
    public TransactionResponse refund(UUID userId, String role, String transactionId, RefundRequest request) {
        requireOwned(userId, role, transactionId);
        return transactionService.refund(transactionId, request.refundId().toString(), request.amountCents());
    }

    private void requireOwned(UUID userId, String role, String transactionId) {
        String merchantId = merchantOf(userId, role);
        transactions.findById(transactionId)
                .filter(t -> merchantId.equals(t.getMerchantId()))
                .orElseThrow(() -> new TransactionNotFoundException(transactionId));
    }

    /** CFL-37 : le commerçant vient du compte connecté, jamais de la requête. */
    public TransactionResponse payByPhone(UUID userId, String role, QrPaymentRequest request) {
        return transactionService.createByPhone(merchantOf(userId, role), request.orderReference(),
                request.amountCents(), request.token(), request.cryptogram());
    }

    public TransactionResponse payAtTerminal(UUID userId, String role, TerminalPaymentRequest request) {
        return transactionService.createAtTerminal(new CreateTransactionRequest(
                merchantOf(userId, role), request.orderReference(), request.amountCents(), "MAD",
                request.cardNumber(), request.expiryMonth(), request.expiryYear(), null));
    }

    private String merchantOf(UUID userId, String role) {
        if (!ROLE_MERCHANT.equals(role)) {
            throw new MerchantAccessDeniedException("Espace réservé aux commerçants");
        }
        return merchantUsers.findById(userId)
                .map(MerchantUser::getMerchantId)
                .orElseThrow(() -> new MerchantAccessDeniedException("Aucun commerçant n'est rattaché à ce compte"));
    }

    /** Rattachement d'un utilisateur MERCHANT du socle à un commerçant (réservé à l'administrateur). */
    @Transactional
    public MerchantLinkResponse link(String role, String merchantId, UUID merchantUserId) {
        if (!ROLE_ADMIN.equals(role)) {
            throw new MerchantAccessDeniedException("Opération réservée à l'administrateur");
        }
        MerchantUser link = merchantUsers.findById(merchantUserId)
                .map(existing -> {
                    existing.relinkTo(merchantId);
                    return existing;
                })
                .orElseGet(() -> merchantUsers.save(new MerchantUser(merchantUserId, merchantId)));
        log.info("Utilisateur commerçant rattaché merchantId={}", merchantId);
        return new MerchantLinkResponse(link.getMerchantId(), link.getUserId());
    }
}
