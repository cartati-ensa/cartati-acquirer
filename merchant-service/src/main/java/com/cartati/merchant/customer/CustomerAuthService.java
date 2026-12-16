package com.cartati.merchant.customer;

import com.cartati.merchant.customer.dto.AuthResponse;
import com.cartati.merchant.customer.dto.CustomerResponse;
import com.cartati.merchant.customer.dto.LoginRequest;
import com.cartati.merchant.customer.dto.RegisterRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Comptes clients de la boutique : inscription, connexion, déconnexion, résolution du jeton.
 *
 * Jeton opaque (32 octets aléatoires) plutôt qu'un JWT : la boutique n'a pas besoin de le
 * partager avec d'autres services, et la déconnexion le révoque vraiment.
 */
@Service
public class CustomerAuthService {

    private static final Logger log = LoggerFactory.getLogger(CustomerAuthService.class);
    static final Duration SESSION_DURATION = Duration.ofDays(7);
    private static final String BEARER = "Bearer ";

    private final CustomerRepository customers;
    private final CustomerSessionRepository sessions;
    private final PasswordEncoder passwordEncoder;
    private final SecureRandom random = new SecureRandom();
    /** Haché factice : un e-mail inconnu coûte le même temps qu'un mot de passe faux. */
    private final String dummyHash;

    public CustomerAuthService(CustomerRepository customers, CustomerSessionRepository sessions,
                               PasswordEncoder passwordEncoder) {
        this.customers = customers;
        this.sessions = sessions;
        this.passwordEncoder = passwordEncoder;
        this.dummyHash = passwordEncoder.encode("cartati-dummy-password");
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
        return openSession(customer);
    }

    public AuthResponse login(LoginRequest req) {
        Optional<Customer> found = customers.findByEmail(normalize(req.email()));
        String hash = found.map(Customer::getPasswordHash).orElse(dummyHash);
        boolean matches = passwordEncoder.matches(req.password(), hash);
        if (found.isEmpty() || !matches) {
            log.info("Échec de connexion client");
            throw new InvalidCredentialsException();
        }
        log.info("Connexion client customerId={}", found.get().getId());
        return openSession(found.get());
    }

    public void logout(String authorizationHeader) {
        token(authorizationHeader).map(CustomerAuthService::sha256).ifPresent(sessions::deleteById);
    }

    /** Client connecté, ou UnauthenticatedException (401). */
    public Customer authenticate(String authorizationHeader) {
        return findAuthenticated(authorizationHeader).orElseThrow(UnauthenticatedException::new);
    }

    /**
     * Pour les routes où la connexion est facultative (création d'un paiement) :
     * pas d'en-tête → vide ; en-tête présent mais jeton invalide ou expiré → 401.
     */
    public Optional<Customer> authenticateIfPresent(String authorizationHeader) {
        if (authorizationHeader == null || authorizationHeader.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(authenticate(authorizationHeader));
    }

    private Optional<Customer> findAuthenticated(String authorizationHeader) {
        Instant now = Instant.now();
        return token(authorizationHeader)
                .map(CustomerAuthService::sha256)
                .flatMap(sessions::findById)
                .filter(s -> !s.isExpired(now))
                .flatMap(s -> customers.findById(s.getCustomerId()));
    }

    private AuthResponse openSession(Customer customer) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        sessions.save(new CustomerSession(sha256(token), customer.getId(), Instant.now().plus(SESSION_DURATION)));
        return new AuthResponse(token, CustomerResponse.from(customer));
    }

    private static Optional<String> token(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.startsWith(BEARER)) {
            return Optional.empty();
        }
        String token = authorizationHeader.substring(BEARER.length()).trim();
        return token.isEmpty() ? Optional.empty() : Optional.of(token);
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

}
