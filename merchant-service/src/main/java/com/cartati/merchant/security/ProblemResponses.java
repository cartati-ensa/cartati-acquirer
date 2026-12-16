package com.cartati.merchant.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;

/** 401 et 403 au même format RFC 7807 que le reste de l'API (champ « code » stable). */
final class ProblemResponses {

    private ProblemResponses() {}

    static void unauthorized(HttpServletRequest request, HttpServletResponse response,
                             AuthenticationException ex) throws IOException {
        response.setHeader("WWW-Authenticate", "Bearer");
        write(response, HttpServletResponse.SC_UNAUTHORIZED, "Non connecté", "UNAUTHENTICATED",
                "Connexion requise ou session expirée");
    }

    static void forbidden(HttpServletRequest request, HttpServletResponse response,
                          AccessDeniedException ex) throws IOException {
        write(response, HttpServletResponse.SC_FORBIDDEN, "Accès refusé", "FORBIDDEN", "Accès refusé");
    }

    private static void write(HttpServletResponse response, int status, String title, String code, String detail)
            throws IOException {
        response.setStatus(status);
        response.setContentType("application/problem+json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"%s\",\"status\":%d,\"code\":\"%s\",\"detail\":\"%s\"}"
                .formatted(title, status, code, detail));
    }
}
