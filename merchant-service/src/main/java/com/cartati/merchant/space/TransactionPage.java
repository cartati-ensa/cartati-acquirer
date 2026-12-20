package com.cartati.merchant.space;

import com.cartati.merchant.transaction.dto.TransactionResponse;
import java.util.List;
import org.springframework.data.domain.Page;

/** Page de transactions (format stable, plutôt que la sérialisation interne de Spring Data). */
public record TransactionPage(
        List<TransactionResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    static TransactionPage from(Page<TransactionResponse> page) {
        return new TransactionPage(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}
