package com.cartati.merchant.transaction;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface TransactionRepository extends JpaRepository<Transaction, String> {
    Optional<Transaction> findByMerchantIdAndOrderReference(String merchantId, String orderReference);
}
