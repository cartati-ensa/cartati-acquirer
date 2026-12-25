package com.cartati.merchant.transaction;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface TransactionRepository extends JpaRepository<Transaction, String>, JpaSpecificationExecutor<Transaction> {
    Optional<Transaction> findByMerchantIdAndOrderReference(String merchantId, String orderReference);

    /** CFL-58 : paiements sans décision et sans OTP demandé, créés avant la date donnée. */
    List<Transaction> findTop50ByStatusAndOtpRequiredFalseAndCreatedAtBeforeOrderByCreatedAtAsc(
            TransactionStatus status, Instant before);
}
