package com.cartati.merchant.customer;

import com.cartati.merchant.customer.dto.AuthResponse;
import com.cartati.merchant.customer.dto.CustomerResponse;
import com.cartati.merchant.customer.dto.LoginRequest;
import com.cartati.merchant.customer.dto.RegisterRequest;
import com.cartati.merchant.transaction.TransactionService;
import com.cartati.merchant.transaction.dto.TransactionResponse;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/**
 * Comptes clients de la boutique de démonstration.
 * Publics sur la gateway (voir PublicRoutes) : le JWT client est vérifié ici par Spring Security (SecurityConfig),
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
    public ResponseEntity<Void> logout(@AuthenticationPrincipal Jwt jwt) {
        auth.logout(jwt);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/auth/me")
    public CustomerResponse me(@AuthenticationPrincipal Jwt jwt) {
        return CustomerResponse.from(auth.current(jwt));
    }

    /** Paiements du client connecté uniquement (identifiant tiré du jeton, jamais d'un paramètre). */
    @GetMapping("/orders")
    public List<TransactionResponse> orders(@AuthenticationPrincipal Jwt jwt) {
        return transactions.findByCustomer(CustomerAuthService.customerId(jwt));
    }
}
