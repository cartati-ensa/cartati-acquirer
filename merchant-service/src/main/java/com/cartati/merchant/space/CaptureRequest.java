package com.cartati.merchant.space;

import jakarta.validation.constraints.Positive;

/** CFL-70 : corps facultatif ; sans montant, la totalité du montant autorisé est capturée. */
public record CaptureRequest(@Positive Long amountCents) {
}
