package com.cartati.merchant.transaction;

import jakarta.persistence.*;
import com.cartati.merchant.money.Money;
import java.math.BigDecimal;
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

    /** Montant en dirhams, BigDecimal à 2 décimales (règle commune n° 1) ; en centimes seulement dans les messages. */
    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "masked_pan", nullable = false)
    private String maskedPan;                // 6 + 4 chiffres (contrats A→B / B→C), ex. 411111******1111

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TransactionStatus status = TransactionStatus.EN_ATTENTE;

    @Column(name = "refusal_code")
    private String refusalCode;

    /** true tant que l'émetteur attend l'OTP du porteur (statut EN_ATTENTE). */
    @Column(name = "otp_required", nullable = false, columnDefinition = "boolean default false")
    private boolean otpRequired;

    /** Code d'autorisation renvoyé par l'émetteur quand la transaction est AUTORISEE. */
    @Column(name = "authorization_code", length = 16)
    private String authorizationCode;

    /** CFL-48 : échéance de l'OTP (EN_ATTENTE), pour l'affichage du compte à rebours côté boutique. */
    @Column(name = "otp_expires_at")
    private Instant otpExpiresAt;

    /** CFL-48 : message lisible renvoyé par l'émetteur (ex. essais OTP restants). Jamais l'OTP. */
    @Column(name = "message", length = 255)
    private String message;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;               // UTC

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** CFL-70 : montant capturé (≤ montant autorisé), base des remboursements (CFL-58). */
    @Column(name = "captured_amount", precision = 19, scale = 2)
    private BigDecimal capturedAmount;

    @Version
    private Long version;                    // protège les accès concurrents

    public Transaction(String merchantId, String orderReference, BigDecimal amount,
                       String currency, String maskedPan) {
        this.transactionId = UUID.randomUUID().toString();
        this.merchantId = merchantId;
        this.orderReference = orderReference;
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Le montant doit être strictement positif");
        }
        this.amount = amount.setScale(Money.SCALE, java.math.RoundingMode.UNNECESSARY);
        this.currency = currency;
        this.maskedPan = maskedPan;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    /** Montant en centimes, pour les messages (contrats, réponses JSON). */
    public long getAmountCents() {
        return Money.toCents(amount);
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

    /**
     * Applique la décision reçue du switch. Une réponse EN_ATTENTE (OTP demandé) laisse le statut
     * inchangé sans lever d'erreur ; toute autre transition passe par {@link #changeStatus}.
     */
    public void applyDecision(TransactionStatus next, String refusalCode,
                              boolean otpRequired, String authorizationCode) {
        applyDecision(next, refusalCode, otpRequired, authorizationCode, null, null);
    }

    /** CFL-48 : variante propageant l'échéance OTP et le message lisible renvoyés par l'émetteur. */
    public void applyDecision(TransactionStatus next, String refusalCode,
                              boolean otpRequired, String authorizationCode,
                              Instant otpExpiresAt, String message) {
        if (next == status) {
            this.refusalCode = refusalCode;
            this.updatedAt = Instant.now();
        } else {
            changeStatus(next, refusalCode);
        }
        this.otpRequired = next == TransactionStatus.EN_ATTENTE && otpRequired;
        this.otpExpiresAt = this.otpRequired ? otpExpiresAt : null;
        this.authorizationCode = next == TransactionStatus.AUTORISEE ? authorizationCode : null;
        this.message = message;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    /** CFL-70 : AUTORISEE → CAPTUREE. Le code d'autorisation est conservé. */
    public void markCaptured(BigDecimal amount) {
        changeStatus(TransactionStatus.CAPTUREE, null);
        this.capturedAmount = amount.setScale(Money.SCALE, java.math.RoundingMode.UNNECESSARY);
    }
}
