package com.cartati.merchant.transaction;

import com.cartati.merchant.transaction.dto.CreateTransactionRequest;
import com.cartati.merchant.transaction.dto.OtpRequest;
import com.cartati.merchant.transaction.dto.TransactionResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/transactions")
public class TransactionController {
    private final TransactionService service;
    public TransactionController(TransactionService service) { this.service = service; }

    @PostMapping
    public ResponseEntity<TransactionResponse> create(@Valid @RequestBody CreateTransactionRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(req));
    }

    /** État courant : la boutique l'interroge quand la réponse est EN_ATTENTE (rafraîchi via A→B→C). */
    @GetMapping("/{transactionId}")
    public TransactionResponse get(@PathVariable String transactionId) {
        return service.getState(transactionId);
    }

    /** OTP saisi par le porteur pour un paiement en ligne. */
    @PostMapping("/{transactionId}/otp")
    public TransactionResponse submitOtp(@PathVariable String transactionId,
                                         @Valid @RequestBody OtpRequest req) {
        return service.submitOtp(transactionId, req.otp());
    }
}
