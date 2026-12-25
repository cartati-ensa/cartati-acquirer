package com.cartati.merchant.space;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.UUID;

/**
 * CFL-58 : remboursement total ou partiel. refundId est généré par l'écran et renvoyé à l'identique lors
 * d'un nouvel essai : c'est lui qui empêche de rembourser deux fois.
 */
public record RefundRequest(@NotNull UUID refundId, @NotNull @Positive Long amountCents) {
}
