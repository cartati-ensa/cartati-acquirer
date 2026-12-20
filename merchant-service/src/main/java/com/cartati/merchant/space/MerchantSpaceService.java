package com.cartati.merchant.space;

import com.cartati.merchant.transaction.Transaction;
import com.cartati.merchant.transaction.TransactionRepository;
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

    public MerchantSpaceService(MerchantUserRepository merchantUsers, TransactionRepository transactions) {
        this.merchantUsers = merchantUsers;
        this.transactions = transactions;
    }

    /**
     * Transactions du commerçant de l'appelant, les plus récentes d'abord. Dates en UTC, bornes incluses
     * (from = début du jour, to = fin du jour).
     */
    @Transactional(readOnly = true)
    public TransactionPage list(UUID userId, String role, TransactionStatus status,
                                LocalDate from, LocalDate to, int page, int size) {
        if (!ROLE_MERCHANT.equals(role)) {
            throw new MerchantAccessDeniedException("Espace réservé aux commerçants");
        }
        String merchantId = merchantUsers.findById(userId)
                .map(MerchantUser::getMerchantId)
                .orElseThrow(() -> new MerchantAccessDeniedException("Aucun commerçant n'est rattaché à ce compte"));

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
