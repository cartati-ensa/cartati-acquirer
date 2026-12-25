package com.cartati.merchant.exception;

import com.cartati.merchant.transaction.IdempotencyConflictException;
import com.cartati.merchant.transaction.InvalidTransactionStateException;
import com.cartati.merchant.transaction.SwitchCallException;
import com.cartati.merchant.transaction.TransactionNotFoundException;

import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Erreurs techniques au format RFC 7807 (ProblemDetail + code), comme le socle et les contrats. */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(com.cartati.merchant.space.MissingIdentityException.class)
    public ProblemDetail handleMissingIdentity(com.cartati.merchant.space.MissingIdentityException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, ex.getMessage());
        problem.setTitle("Authentification requise");
        problem.setProperty("code", "UNAUTHENTICATED");
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    @ExceptionHandler(com.cartati.merchant.space.MerchantAccessDeniedException.class)
    public ProblemDetail handleMerchantAccessDenied(com.cartati.merchant.space.MerchantAccessDeniedException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, ex.getMessage());
        problem.setTitle("Accès refusé");
        problem.setProperty("code", "FORBIDDEN");
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    @ExceptionHandler(com.cartati.merchant.transaction.InvalidCaptureAmountException.class)
    public ProblemDetail handleInvalidCaptureAmount(com.cartati.merchant.transaction.InvalidCaptureAmountException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
        problem.setTitle("Montant de capture invalide");
        problem.setProperty("code", "INVALID_CAPTURE_AMOUNT");
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    @ExceptionHandler(com.cartati.merchant.transaction.InvalidRefundAmountException.class)
    public ProblemDetail handleInvalidRefundAmount(com.cartati.merchant.transaction.InvalidRefundAmountException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
        problem.setTitle("Montant de remboursement invalide");
        problem.setProperty("code", "INVALID_REFUND_AMOUNT");
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    public ProblemDetail handleIdempotencyConflict(IdempotencyConflictException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setTitle("Conflit d'idempotence");
        problem.setProperty("code", "IDEMPOTENCY_CONFLICT");
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    @ExceptionHandler(SwitchCallException.class)
    public ProblemDetail handleSwitchTimeout(SwitchCallException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage());
        problem.setTitle("Switch injoignable");
        problem.setProperty("code", "SWITCH_UNAVAILABLE");
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    @ExceptionHandler(TransactionNotFoundException.class)
    public ProblemDetail handleNotFound(TransactionNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        problem.setTitle("Transaction introuvable");
        problem.setProperty("code", "TRANSACTION_NOT_FOUND");
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    @ExceptionHandler(InvalidTransactionStateException.class)
    public ProblemDetail handleInvalidState(InvalidTransactionStateException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setTitle("État de transaction incompatible");
        problem.setProperty("code", "INVALID_STATE");
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    /**
     * Échec de validation d'un corps {@code @Valid} (OTP, PAN, CVV, devise, montant…).
     * On ne journalise ni ne renvoie JAMAIS la valeur rejetée, le DTO, le BindingResult
     * ou {@code ex.getMessage()} : seuls les noms de champs invalides et un code stable.
     * Le resolver par défaut de Spring consignait sinon la valeur rejetée en clair.
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException ex) {
        List<String> fields = ex.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getField)
                .distinct()
                .sorted()
                .toList();
        log.warn("Requête invalide rejetée (code=VALIDATION_ERROR, champs={})", fields);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "Un ou plusieurs champs de la requête sont invalides.");
        problem.setTitle("Requête invalide");
        problem.setProperty("code", "VALIDATION_ERROR");
        problem.setProperty("fields", fields);
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    /**
     * Corps JSON illisible ou mal typé (type incorrect, JSON tronqué…). Le message brut de
     * Jackson peut recopier la valeur saisie (PAN, CVV, OTP) : on consigne et on renvoie un
     * détail constant, sans {@code ex.getMessage()}, le corps HTTP ni la valeur.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleUnreadable(HttpMessageNotReadableException ex) {
        log.warn("Corps de requête illisible rejeté (code=MALFORMED_REQUEST)");
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "Le corps de la requête est illisible ou mal formé.");
        problem.setTitle("Requête invalide");
        problem.setProperty("code", "MALFORMED_REQUEST");
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }
}
