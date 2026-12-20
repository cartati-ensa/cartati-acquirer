package com.cartati.merchant.space;

import com.cartati.merchant.transaction.TransactionStatus;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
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
}
