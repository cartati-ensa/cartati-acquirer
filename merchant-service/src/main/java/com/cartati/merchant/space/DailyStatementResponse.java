package com.cartati.merchant.space;

import com.cartati.merchant.money.Money;
import com.cartati.merchant.transaction.TransactionStatus;
import java.time.LocalDate;
import java.util.List;

/** CFL-59 : relevé envoyé à l'écran, montants en centimes (règle commune n° 1). */
public record DailyStatementResponse(String merchantId, LocalDate date, String currency, List<Line> totals,
                                     long capturedCents, long refundedCents, long netCents) {

    public record Line(TransactionStatus status, long count, long amountCents, long refundedCents) {
    }

    static DailyStatementResponse from(DailyStatement s) {
        return new DailyStatementResponse(s.merchantId(), s.date(), "MAD",
                s.totals().stream().map(t -> new Line(t.status(), t.count(),
                        Money.toCents(t.amount()), Money.toCents(t.refunded()))).toList(),
                Money.toCents(s.captured()), Money.toCents(s.refunded()), Money.toCents(s.net()));
    }
}
