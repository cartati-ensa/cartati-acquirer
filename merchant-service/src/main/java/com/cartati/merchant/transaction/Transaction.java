package com.cartati.merchant.transaction;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;


@Entity
@Getter
@NoArgsConstructor(access = lombok.AccessLevel.PROTECTED)
@Table(name = "transactions",
       uniqueConstraints = @UniqueConstraint(columnNames = {"merchant_id", "order_reference"}))
public class Transaction {

    @Id
    @Column(name = "transaction_id", nullable = false, updatable = false, length = 36)
    private String transactionId;            // UUID généré par A, jamais modifié

    @Column(name = "merchant_id", nullable = false)
    private String merchantId;

    @Column(name = "order_reference", nullable = false)
    private String orderReference;           // clé d'idempotence côté commerçant

    @Column(name = "amount_cents", nullable = false)
    private long amountCents;                // centimes, jamais double

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "masked_pan", nullable = false)
    private String maskedPan;                // 6 + 4 chiffres (contrats A→B / B→C), ex. 411111******1111

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TransactionStatus status = TransactionStatus.EN_ATTENTE;

    @Column(name = "refusal_code")
    private String refusalCode;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;               // UTC

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;                    // protège les accès concurrents

    public Transaction(String merchantId, String orderReference, long amountCents,
                       String currency, String maskedPan) {
        this.transactionId = UUID.randomUUID().toString();
        this.merchantId = merchantId;
        this.orderReference = orderReference;
        this.amountCents = amountCents;
        this.currency = currency;
        this.maskedPan = maskedPan;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public void changeStatus(TransactionStatus next, String refusalCode) {
        if (!status.canTransitionTo(next)) {
            throw new IllegalStateException(
                "Transition interdite : " + status + " -> " + next);
        }
        this.status = next;
        this.refusalCode = refusalCode;
        this.updatedAt = Instant.now();
    }

}