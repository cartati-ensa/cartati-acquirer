package com.bankati.gateway.security;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "bankati.jwt")
public class JwtGatewayProperties {

    private String secret;

    @PostConstruct
    void validate() {
        if (secret == null || secret.length() < 32)
            throw new IllegalStateException("JWT_SECRET doit faire au moins 32 caractères");
    }

    public String getSecret() { return secret; }
    public void setSecret(String secret) { this.secret = secret; }
}
