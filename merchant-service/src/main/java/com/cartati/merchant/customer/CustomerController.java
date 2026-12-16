package com.cartati.merchant.customer;

import com.cartati.merchant.customer.dto.AuthResponse;
import com.cartati.merchant.customer.dto.CustomerResponse;
import com.cartati.merchant.customer.dto.LoginRequest;
import com.cartati.merchant.customer.dto.RegisterRequest;
import com.cartati.merchant.transaction.TransactionService;
import com.cartati.merchant.transaction.dto.TransactionResponse;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Comptes clients de la boutique de démonstration.
 * Publics sur la gateway (voir PublicRoutes) : le jeton de session est vérifié ici, pas par la gateway,
 * car ce n'est pas un utilisateur de la banque (user-service).
 */
@RestController
@RequestMapping("/api/shop")
public class CustomerController {

    private final CustomerAuthService auth;
    private final TransactionService transactions;

    public CustomerController(CustomerAuthService auth, TransactionService transactions) {
        this.auth = auth;
        this.transactions = transactions;
    }

    @PostMapping("/auth/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(auth.register(req));
    }

    @PostMapping("/auth/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest req) {
        return auth.login(req);
    }

    @PostMapping("/auth/logout")
    public ResponseEntity<Void> logout(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        auth.logout(authorization);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/auth/me")
    public CustomerResponse me(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        return CustomerResponse.from(auth.authenticate(authorization));
    }

    /** Historique des paiements du client connecté, du plus récent au plus ancien. */
    @GetMapping("/orders")
    public List<TransactionResponse> orders(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        return transactions.findByCustomer(auth.authenticate(authorization).getId());
    }
}
