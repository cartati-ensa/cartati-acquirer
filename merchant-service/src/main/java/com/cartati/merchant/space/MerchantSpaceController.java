package com.cartati.merchant.space;

import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import com.cartati.merchant.transaction.TransactionStatus;
import com.cartati.merchant.transaction.dto.TransactionResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * CFL-57 : espace commerçant. Routes protégées par la Gateway (JWT obligatoire) ; X-User-Id et X-User-Role
 * sont injectés par la Gateway et jamais repris du client.
 */
@RestController
public class MerchantSpaceController {

    static final String USER_ID_HEADER = "X-User-Id";
    static final String USER_ROLE_HEADER = "X-User-Role";

    private final MerchantSpaceService service;

    public MerchantSpaceController(MerchantSpaceService service) {
        this.service = service;
    }

    /** Liste paginée des transactions du commerçant, filtrable par statut et par dates (UTC, incluses). */
    @GetMapping("/api/transactions")
    public TransactionPage list(
            @RequestHeader(value = USER_ID_HEADER, required = false) UUID userId,
            @RequestHeader(value = USER_ROLE_HEADER, required = false) String role,
            @RequestParam(required = false) TransactionStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        requireIdentity(userId, role);
        return service.list(userId, role, status, from, to, page, size);
    }

    /** CFL-59 : relevé journalier, totaux par statut (jour UTC, aujourd'hui par défaut). */
    @GetMapping("/api/transactions/daily-statement")
    public DailyStatementResponse dailyStatement(
            @RequestHeader(value = USER_ID_HEADER, required = false) UUID userId,
            @RequestHeader(value = USER_ROLE_HEADER, required = false) String role,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        requireIdentity(userId, role);
        return DailyStatementResponse.from(service.dailyStatement(userId, role, date));
    }

    /** CFL-59 : le même relevé en CSV. */
    @GetMapping("/api/transactions/daily-statement.csv")
    public ResponseEntity<byte[]> dailyStatementCsv(
            @RequestHeader(value = USER_ID_HEADER, required = false) UUID userId,
            @RequestHeader(value = USER_ROLE_HEADER, required = false) String role,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        requireIdentity(userId, role);
        DailyStatement statement = service.dailyStatement(userId, role, date);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("releve-" + statement.date() + ".csv").build().toString())
                .body(statement.toCsv().getBytes(StandardCharsets.UTF_8));
    }

    /** CFL-70 : capture d'une transaction autorisée du commerçant (montant facultatif, total par défaut). */
    @PostMapping("/api/transactions/{transactionId}/capture")
    public TransactionResponse capture(
            @RequestHeader(value = USER_ID_HEADER, required = false) UUID userId,
            @RequestHeader(value = USER_ROLE_HEADER, required = false) String role,
            @PathVariable String transactionId,
            @Valid @RequestBody(required = false) CaptureRequest request) {
        requireIdentity(userId, role);
        return service.capture(userId, role, transactionId, request == null ? null : request.amountCents());
    }

    /** CFL-58 : annulation d'une transaction du commerçant, avant capture. */
    @PostMapping("/api/transactions/{transactionId}/cancel")
    public TransactionResponse cancel(
            @RequestHeader(value = USER_ID_HEADER, required = false) UUID userId,
            @RequestHeader(value = USER_ROLE_HEADER, required = false) String role,
            @PathVariable String transactionId) {
        requireIdentity(userId, role);
        return service.cancel(userId, role, transactionId);
    }

    /** CFL-58 : remboursement total ou partiel d'une transaction capturée du commerçant. */
    @PostMapping("/api/transactions/{transactionId}/refunds")
    public TransactionResponse refund(
            @RequestHeader(value = USER_ID_HEADER, required = false) UUID userId,
            @RequestHeader(value = USER_ROLE_HEADER, required = false) String role,
            @PathVariable String transactionId,
            @Valid @RequestBody RefundRequest request) {
        requireIdentity(userId, role);
        return service.refund(userId, role, transactionId, request);
    }

    /**
     * CFL-37 : paiement au terminal. Réservé au commerçant connecté : la banque n'y demande ni CVV ni code,
     * une route publique permettrait donc de contourner ces deux contrôles.
     */
    @PostMapping("/api/transactions/terminal")
    public ResponseEntity<TransactionResponse> payAtTerminal(
            @RequestHeader(value = USER_ID_HEADER, required = false) UUID userId,
            @RequestHeader(value = USER_ROLE_HEADER, required = false) String role,
            @Valid @RequestBody TerminalPaymentRequest request) {
        requireIdentity(userId, role);
        return ResponseEntity.status(HttpStatus.CREATED).body(service.payAtTerminal(userId, role, request));
    }

    /** Rattache un utilisateur MERCHANT du socle à un commerçant (ADMIN uniquement). */
    @PutMapping("/api/merchants/{merchantId}/users/{merchantUserId}")
    public MerchantLinkResponse link(
            @RequestHeader(value = USER_ID_HEADER, required = false) UUID userId,
            @RequestHeader(value = USER_ROLE_HEADER, required = false) String role,
            @PathVariable @Pattern(regexp = "[A-Za-z0-9-]{1,64}") String merchantId,
            @PathVariable UUID merchantUserId) {
        requireIdentity(userId, role);
        return service.link(role, merchantId, merchantUserId);
    }

    private static void requireIdentity(UUID userId, String role) {
        if (userId == null || role == null) {
            throw new MissingIdentityException();
        }
    }

    /** CFL-37 : paiement au terminal avec le QR code du téléphone du client. Mêmes règles d'accès. */
    @PostMapping("/api/transactions/terminal/qr")
    public ResponseEntity<TransactionResponse> payByPhone(
            @RequestHeader(value = USER_ID_HEADER, required = false) UUID userId,
            @RequestHeader(value = USER_ROLE_HEADER, required = false) String role,
            @Valid @RequestBody QrPaymentRequest request) {
        requireIdentity(userId, role);
        return ResponseEntity.status(HttpStatus.CREATED).body(service.payByPhone(userId, role, request));
    }
}
