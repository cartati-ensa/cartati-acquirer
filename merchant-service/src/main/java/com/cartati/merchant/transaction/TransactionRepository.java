package com.cartati.merchant.transaction;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TransactionRepository extends JpaRepository<Transaction, String> {
    Optional<Transaction> findByMerchantIdAndOrderReference(String merchantId, String orderReference);

    List<Transaction> findByCustomerIdOrderByCreatedAtDesc(UUID customerId);
}
