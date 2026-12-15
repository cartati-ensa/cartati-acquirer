package com.cartati.merchant.transaction;

import com.cartati.merchant.transaction.dto.CreateTransactionRequest;
import com.cartati.merchant.transaction.dto.TransactionResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransactionService {
    private static final Logger log = LoggerFactory.getLogger(TransactionService.class);
    private final TransactionRepository repository;

    public TransactionService(TransactionRepository repository) { this.repository = repository; }

    @Transactional
    public TransactionResponse create(CreateTransactionRequest req) {
        // Idempotence : même demande deux fois = même transaction
        return repository.findByMerchantIdAndOrderReference(req.merchantId(), req.orderReference())
            .map(TransactionResponse::from)
            .orElseGet(() -> {
                Transaction t = new Transaction(req.merchantId(), req.orderReference(),
                        req.amountCents(), req.currency(), maskPan(req.cardNumber()));
                repository.save(t);
                MDC.put("transactionId", t.getTransactionId());
                try {
                    log.info("Transaction créée amountCents={} status={}", t.getAmountCents(), t.getStatus());
                } finally {
                    MDC.remove("transactionId");
                }
                return TransactionResponse.from(t);
            });
    }

    static String maskPan(String pan) {
        return pan.substring(0, 4) + "*".repeat(pan.length() - 8) + pan.substring(pan.length() - 4);
    }
}