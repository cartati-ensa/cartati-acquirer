package com.bankati.user.security;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "bankati.jwt")
public class JwtProperties {

    @PostConstruct
    void validate() {
        if (secret == null || secret.length() < 32)
            throw new IllegalStateException("JWT_SECRET doit faire au moins 32 caractères");
    }

    /** Clé secrète HMAC-SHA256, Base64, min 32 caractères. Obligatoire en prod via JWT_SECRET. */
    private String secret;

    /** Durée de validité d'un token normal en secondes (défaut : 3600 = 1 h). */
    private long expirationSeconds = 3600;

    /** Durée de validité d'un token "change-password only" en secondes (défaut : 600 = 10 min). */
    private long passwordChangeExpirationSeconds = 600;

    public String getSecret() { return secret; }
    public void setSecret(String secret) { this.secret = secret; }

    public long getExpirationSeconds() { return expirationSeconds; }
    public void setExpirationSeconds(long expirationSeconds) { this.expirationSeconds = expirationSeconds; }

    public long getPasswordChangeExpirationSeconds() { return passwordChangeExpirationSeconds; }
    public void setPasswordChangeExpirationSeconds(long v) { this.passwordChangeExpirationSeconds = v; }
}
