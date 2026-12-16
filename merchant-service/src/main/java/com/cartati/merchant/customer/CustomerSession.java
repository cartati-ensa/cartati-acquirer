package com.cartati.merchant.customer;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Session de connexion d'un client. Seul le SHA-256 du jeton est stocké :
 * une fuite de la base ne donne pas de jeton utilisable.
 */
@Entity
@Getter
@NoArgsConstructor(access = lombok.AccessLevel.PROTECTED)
@Table(name = "customer_sessions")
public class CustomerSession {

    @Id
    @Column(name = "token_hash", length = 64)
    private String tokenHash;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    public CustomerSession(String tokenHash, UUID customerId, Instant expiresAt) {
        this.tokenHash = tokenHash;
        this.customerId = customerId;
        this.expiresAt = expiresAt;
    }

    public boolean isExpired(Instant now) {
        return !now.isBefore(expiresAt);
    }
}
