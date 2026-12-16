package com.cartati.merchant.security;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/** Émission et révocation des JWT clients. Le jeton ne contient que des identifiants, aucune donnée personnelle. */
@Service
public class ShopTokenService {

    private static final Logger log = LoggerFactory.getLogger(ShopTokenService.class);

    private final JwtEncoder encoder;
    private final RevokedTokenRepository revokedTokens;
    private final Duration validity;

    public ShopTokenService(JwtEncoder encoder, RevokedTokenRepository revokedTokens,
                            @Value("${shop.jwt.validity-minutes:60}") long validityMinutes) {
        this.encoder = encoder;
        this.revokedTokens = revokedTokens;
        this.validity = Duration.ofMinutes(validityMinutes);
    }

    public record IssuedToken(String value, Instant expiresAt) {}

    public IssuedToken issue(UUID customerId) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(validity);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ShopJwt.ISSUER)
                .audience(List.of(ShopJwt.AUDIENCE))
                .subject(customerId.toString())
                .id(UUID.randomUUID().toString())
                .issuedAt(now)
                .notBefore(now)
                .expiresAt(expiresAt)
                .claim("scope", ShopJwt.SCOPE)
                .build();
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        return new IssuedToken(token, expiresAt);
    }

    /** Déconnexion : le jeton est refusé jusqu'à son expiration. */
    public void revoke(Jwt jwt) {
        if (jwt.getId() != null && jwt.getExpiresAt() != null) {
            revokedTokens.save(new RevokedToken(jwt.getId(), jwt.getExpiresAt()));
        }
    }

    /** Toutes les heures : les jetons révoqués déjà expirés n'ont plus besoin d'être gardés. */
    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT5M")
    public void purgeExpired() {
        long deleted = revokedTokens.deleteByExpiresAtBefore(Instant.now());
        if (deleted > 0) {
            log.info("Jetons révoqués expirés supprimés : {}", deleted);
        }
    }
}
