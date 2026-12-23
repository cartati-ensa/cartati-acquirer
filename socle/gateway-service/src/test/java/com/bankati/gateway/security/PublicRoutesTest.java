package com.bankati.gateway.security;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import static org.assertj.core.api.Assertions.assertThat;

class PublicRoutesTest {

    private static final String ID = "3f6c1a52-8e4b-4d1f-9a7e-2b5c6d7e8f90";

    @Test
    void login_est_public() {
        assertThat(PublicRoutes.isPublic(HttpMethod.POST, "/api/auth/login")).isTrue();
    }

    @Test
    void paiement_en_ligne_est_public() {
        assertThat(PublicRoutes.isPublic(HttpMethod.POST, "/api/transactions")).isTrue();
        assertThat(PublicRoutes.isPublic(HttpMethod.GET, "/api/transactions/" + ID)).isTrue();
        assertThat(PublicRoutes.isPublic(HttpMethod.POST, "/api/transactions/" + ID + "/otp")).isTrue();
    }

    @Test
    void liste_des_transactions_reste_protegee() {
        assertThat(PublicRoutes.isPublic(HttpMethod.GET, "/api/transactions")).isFalse();
    }

    @Test
    void mauvaise_methode_reste_protegee() {
        assertThat(PublicRoutes.isPublic(HttpMethod.DELETE, "/api/transactions/" + ID)).isFalse();
        assertThat(PublicRoutes.isPublic(HttpMethod.GET, "/api/transactions/" + ID + "/otp")).isFalse();
    }

    @Test
    void chemins_detournes_restent_proteges() {
        assertThat(PublicRoutes.isPublic(HttpMethod.GET, "/api/transactions/../users")).isFalse();
        assertThat(PublicRoutes.isPublic(HttpMethod.GET, "/api/transactions/" + ID + "/../../users")).isFalse();
        assertThat(PublicRoutes.isPublic(HttpMethod.POST, "/api/auth/loginX")).isFalse();
        assertThat(PublicRoutes.isPublic(HttpMethod.GET, "/api/users")).isFalse();
        assertThat(PublicRoutes.isPublic(HttpMethod.POST, "/api/transactions/pas-un-uuid/otp")).isFalse();
    }

    /** CFL-37 : au terminal, ni CVV ni code. La route ne doit jamais devenir publique. */
    @Test
    void le_terminal_reste_protege() {
        assertThat(PublicRoutes.isPublic(HttpMethod.POST, "/api/transactions/terminal")).isFalse();
    }
}
