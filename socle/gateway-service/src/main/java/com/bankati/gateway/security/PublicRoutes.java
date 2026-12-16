package com.bankati.gateway.security;

import org.springframework.http.HttpMethod;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Routes accessibles sans JWT.
 *
 * - Connexion : POST /api/auth/login
 * - Paiement en ligne (CFL-36) : comme dans une vraie boutique, l'acheteur paie avec sa carte
 *   sans compte CARTATI ; il est authentifié par sa banque (CVV, OTP), pas par la gateway.
 *     POST /api/transactions                 création du paiement
 *     GET  /api/transactions/{uuid}          suivi d'un paiement en attente
 *     POST /api/transactions/{uuid}/otp      envoi de l'OTP
 *
 * - Comptes clients de la boutique (merchant-service) : ce ne sont pas des utilisateurs de la banque,
 *   merchant-service vérifie lui-même leur jeton de session.
 *     POST /api/shop/auth/register | login | logout,  GET /api/shop/auth/me,  GET /api/shop/orders
 *
 * Correspondance exacte (méthode + chemin complet) : "/api/transactions/../users" ou
 * "GET /api/transactions" (liste des transactions du commerçant) restent protégés.
 */
public final class PublicRoutes {

    private static final String UUID = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";

    private record Rule(HttpMethod method, Pattern path) {}

    private static final List<Rule> RULES = List.of(
            new Rule(null, Pattern.compile("/api/auth/login")),
            new Rule(HttpMethod.POST, Pattern.compile("/api/transactions")),
            new Rule(HttpMethod.GET, Pattern.compile("/api/transactions/" + UUID)),
            new Rule(HttpMethod.POST, Pattern.compile("/api/transactions/" + UUID + "/otp")),
            new Rule(HttpMethod.POST, Pattern.compile("/api/shop/auth/(register|login|logout)")),
            new Rule(HttpMethod.GET, Pattern.compile("/api/shop/auth/me")),
            new Rule(HttpMethod.GET, Pattern.compile("/api/shop/orders"))
    );

    private PublicRoutes() {}

    public static boolean isPublic(HttpMethod method, String path) {
        if (path == null) {
            return false;
        }
        for (Rule rule : RULES) {
            boolean methodOk = rule.method() == null || rule.method().equals(method);
            if (methodOk && rule.path().matcher(path).matches()) {
                return true;
            }
        }
        return false;
    }
}
