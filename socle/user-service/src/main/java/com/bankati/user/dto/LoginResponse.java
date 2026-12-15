package com.bankati.user.dto;

import com.bankati.user.domain.Role;

import java.util.UUID;

/**
 * Réponse à une connexion réussie.
 *
 * CFL-32 : le token JWT est désormais inclus.
 * Si {@code passwordChangeRequired} est vrai, le token est limité au seul endpoint
 * {@code POST /api/auth/change-password} (durée réduite, claim {@code mustChangePassword=true}).
 */
public record LoginResponse(
        UUID userId,
        Role role,
        boolean passwordChangeRequired,
        String token
) {
}
