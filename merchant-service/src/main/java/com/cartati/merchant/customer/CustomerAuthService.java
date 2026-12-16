package com.cartati.merchant.customer;

import com.cartati.merchant.customer.dto.AuthResponse;
import com.cartati.merchant.customer.dto.CustomerResponse;
import com.cartati.merchant.customer.dto.LoginRequest;
import com.cartati.merchant.customer.dto.RegisterRequest;
import com.cartati.merchant.security.ShopTokenService;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

/**
 * Comptes clients de la boutique : inscription, connexion (JWT), déconnexion (révocation du jeton).
 * Jamais de mot de passe, de jeton ni d'e-mail dans les logs : seulement l'identifiant du client.
 */
@Service
public class CustomerAuthService {

    private static final Logger log = LoggerFactory.getLogger(CustomerAuthService.class);

    private final CustomerRepository customers;
    private final PasswordEncoder passwordEncoder;
    private final ShopTokenService tokens;
    /** Haché factice : un e-mail inconnu coûte le même temps qu'un mot de passe faux (pas d'énumération par le temps). */
    private final String dummyHash;

    public CustomerAuthService(CustomerRepository customers, PasswordEncoder passwordEncoder, ShopTokenService tokens) {
        this.customers = customers;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    public AuthResponse register(RegisterRequest req) {
        String email = normalize(req.email());
        if (customers.existsByEmail(email)) {
            throw new EmailAlreadyUsedException();
        }
        Customer customer = new Customer(req.fullName().trim(), email, passwordEncoder.encode(req.password()));
        try {
            customers.saveAndFlush(customer);
        } catch (DataIntegrityViolationException concurrentInsert) {
            throw new EmailAlreadyUsedException();
        }
        log.info("Compte client créé customerId={}", customer.getId());
        return session(customer);
    }

    public AuthResponse login(LoginRequest req) {
        Instant now = Instant.now();
        Optional<Customer> found = customers.findByEmail(normalize(req.email()));
        if (found.isEmpty()) {
            passwordEncoder.matches(req.password(), dummyHash);
            log.info("Échec de connexion client : compte inconnu");
            throw new InvalidCredentialsException();
        }
        Customer customer = found.get();
        // Compte bloqué : le mot de passe n'est même pas vérifié (l'attaque ne progresse pas)
        if (customer.isLocked(now)) {
            log.info("Connexion refusée, compte bloqué customerId={}", customer.getId());
            throw new AccountLockedException();
        }
        if (!passwordEncoder.matches(req.password(), customer.getPasswordHash())) {
            customer.registerFailedLogin(now);
            customers.save(customer);
            log.info("Échec de connexion client customerId={} bloqué={}", customer.getId(), customer.isLocked(now));
            throw new InvalidCredentialsException();
        }
        if (customer.getFailedLoginAttempts() > 0 || customer.getLockedUntil() != null) {
            customer.resetFailedLogins();
            customers.save(customer);
        }
        log.info("Connexion client customerId={}", customer.getId());
        return session(customer);
    }

    public void logout(Jwt jwt) {
        tokens.revoke(jwt);
        log.info("Déconnexion client customerId={}", jwt.getSubject());
    }

    /** Client du jeton ; 401 si le compte n'existe plus. */
    public Customer current(Jwt jwt) {
        return customers.findById(customerId(jwt)).orElseThrow(UnauthenticatedException::new);
    }

    public static UUID customerId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new UnauthenticatedException();
        }
    }

    private AuthResponse session(Customer customer) {
        ShopTokenService.IssuedToken token = tokens.issue(customer.getId());
        return new AuthResponse(token.value(), token.expiresAt(), CustomerResponse.from(customer));
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
