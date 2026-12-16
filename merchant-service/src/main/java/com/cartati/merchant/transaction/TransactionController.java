package com.cartati.merchant.transaction;

import com.cartati.merchant.customer.CustomerAuthService;
import com.cartati.merchant.customer.Customer;
import com.cartati.merchant.transaction.dto.CreateTransactionRequest;
import com.cartati.merchant.transaction.dto.OtpRequest;
import com.cartati.merchant.transaction.dto.TransactionResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/transactions")
public class TransactionController {
    private final TransactionService service;
    private final CustomerAuthService customerAuth;

    public TransactionController(TransactionService service, CustomerAuthService customerAuth) {
        this.service = service;
        this.customerAuth = customerAuth;
    }

    /**
     * Connexion client facultative : avec un jeton de la boutique, le paiement est rattaché au compte
     * (page « Mes commandes ») ; sans en-tête, paiement sans compte (terminal de paiement).
     */
    @PostMapping
    public ResponseEntity<TransactionResponse> create(
            @Valid @RequestBody CreateTransactionRequest req,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        UUID customerId = customerAuth.authenticateIfPresent(authorization).map(Customer::getId).orElse(null);
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(req, customerId));
    }

    /** État courant : la boutique l'interroge quand la réponse est EN_ATTENTE. */
    @GetMapping("/{transactionId}")
    public TransactionResponse get(@PathVariable String transactionId) {
        return service.findById(transactionId);
    }

    /** OTP saisi par le porteur pour un paiement en ligne. */
    @PostMapping("/{transactionId}/otp")
    public TransactionResponse submitOtp(@PathVariable String transactionId,
                                         @Valid @RequestBody OtpRequest req) {
        return service.submitOtp(transactionId, req.otp());
    }
}
