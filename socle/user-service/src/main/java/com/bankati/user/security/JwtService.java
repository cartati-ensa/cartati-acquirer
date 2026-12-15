package com.bankati.user.security;

import com.bankati.user.domain.Role;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * CFL-32 – Émet un JWT signé HMAC-SHA256.
 *
 * Claims :
 *   sub              → userId (UUID)
 *   role             → rôle de l'utilisateur (ADMIN, AGENT, CLIENT)
 *   mustChangePassword → true si mot de passe provisoire non encore changé
 *   exp              → date d'expiration (réduite si mustChangePassword = true)
 */
@Service
public class JwtService {

    private final JwtProperties properties;

    public JwtService(JwtProperties properties) {
        this.properties = properties;
    }

    public String generateToken(UUID userId, Role role, boolean mustChangePassword) {
        Instant now = Instant.now();
        long ttl = mustChangePassword
                ? properties.getPasswordChangeExpirationSeconds()
                : properties.getExpirationSeconds();

        return Jwts.builder()
                .subject(userId.toString())
                .claim("role", role.name())
                .claim("mustChangePassword", mustChangePassword)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(ttl)))
                .signWith(secretKey())
                .compact();
    }

    private SecretKey secretKey() {
        return Keys.hmacShaKeyFor(properties.getSecret().getBytes(StandardCharsets.UTF_8));
    }
}
