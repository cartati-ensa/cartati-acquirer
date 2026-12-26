package com.cartati.merchant.space;

import com.cartati.merchant.money.Money;
import com.cartati.merchant.transaction.StatusTotal;
import com.cartati.merchant.transaction.TransactionStatus;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

/**
 * CFL-59 : relevé d'un jour (UTC) : un total par statut, puis l'encaissé (capturé), le remboursé et le net.
 * Une transaction seulement autorisée n'est pas encaissée. Tout est calculé en BigDecimal.
 */
public record DailyStatement(String merchantId, LocalDate date, List<StatusTotal> totals,
                             BigDecimal captured, BigDecimal refunded, BigDecimal net) {

    /** Les statuts sans transaction apparaissent à zéro, toujours dans le même ordre. */
    static DailyStatement of(String merchantId, LocalDate date, List<StatusTotal> found) {
        List<StatusTotal> totals = Arrays.stream(TransactionStatus.values())
                .map(status -> found.stream().filter(t -> t.status() == status).findFirst()
                        .orElseGet(() -> new StatusTotal(status, 0, null, null)))
                .toList();
        BigDecimal captured = totals.stream()
                .filter(t -> t.status() == TransactionStatus.CAPTUREE || t.status() == TransactionStatus.REMBOURSEE)
                .map(StatusTotal::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal refunded = totals.stream().map(StatusTotal::refunded).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new DailyStatement(merchantId, date, totals, captured, refunded, captured.subtract(refunded));
    }

    /** Point-virgule, virgule décimale et BOM UTF-8 : le fichier s'ouvre directement dans Excel en français. */
    String toCsv() {
        StringBuilder csv = new StringBuilder("\uFEFF");
        line(csv, "Relevé du (UTC)", date.toString());
        line(csv, "Commerçant", merchantId);
        line(csv);
        line(csv, "Statut", "Nombre", "Montant (MAD)", "Remboursé (MAD)");
        totals.forEach(t -> line(csv, t.status().name(), Long.toString(t.count()), mad(t.amount()), mad(t.refunded())));
        line(csv);
        line(csv, "Encaissé (MAD)", mad(captured));
        line(csv, "Remboursé (MAD)", mad(refunded));
        line(csv, "Net (MAD)", mad(net));
        return csv.toString();
    }

    private static void line(StringBuilder csv, String... cells) {
        csv.append(String.join(";", cells)).append("\r\n");
    }

    private static String mad(BigDecimal amount) {
        return amount.setScale(Money.SCALE, RoundingMode.UNNECESSARY).toPlainString().replace('.', ',');
    }
}
