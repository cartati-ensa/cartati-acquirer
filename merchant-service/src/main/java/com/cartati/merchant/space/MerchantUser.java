package com.cartati.merchant.space;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * CFL-57 : rattache un utilisateur MERCHANT du socle à un commerçant de la banque acquéreur.
 * Un utilisateur ne voit que les transactions de son commerçant.
 */
@Entity
@Table(name = "merchant_users")
public class MerchantUser {

    @Id
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "merchant_id", nullable = false, length = 64)
    private String merchantId;

    @Column(name = "linked_at", nullable = false)
    private Instant linkedAt;

    protected MerchantUser() {
    }

    public MerchantUser(UUID userId, String merchantId) {
        this.userId = userId;
        this.merchantId = merchantId;
        this.linkedAt = Instant.now();
    }

    public UUID getUserId() {
        return userId;
    }

    public String getMerchantId() {
        return merchantId;
    }

    public void relinkTo(String merchantId) {
        this.merchantId = merchantId;
        this.linkedAt = Instant.now();
    }
}
