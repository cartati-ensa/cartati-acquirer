package com.cartati.merchant.transaction;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface TransactionRepository extends JpaRepository<Transaction, String>, JpaSpecificationExecutor<Transaction> {
    Optional<Transaction> findByMerchantIdAndOrderReference(String merchantId, String orderReference);

    @Query("""
            select new com.cartati.merchant.transaction.TransactionStatusCount(t.status, count(t))
            from Transaction t
            group by t.status""")
    List<TransactionStatusCount> currentCountsByStatus();

    /** CFL-58 : paiements sans décision et sans OTP demandé, créés avant la date donnée. */
    List<Transaction> findTop50ByStatusAndOtpRequiredFalseAndCreatedAtBeforeOrderByCreatedAtAsc(
            TransactionStatus status, Instant before);

    /**
     * CFL-59 : totaux par statut d'un commerçant, créations entre from (inclus) et to (exclu). Le montant est
     * celui capturé s'il existe (une capture peut être partielle), sinon celui demandé.
     */
    @Query("""
            select new com.cartati.merchant.transaction.StatusTotal(
                t.status, count(t), sum(coalesce(t.capturedAmount, t.amount)), sum(t.refundedAmount))
            from Transaction t
            where t.merchantId = :merchantId and t.createdAt >= :from and t.createdAt < :to
            group by t.status""")
    List<StatusTotal> totalsByStatus(String merchantId, Instant from, Instant to);
}
