package com.cartati.merchant.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.cartati.merchant.customer.dto.AuthResponse;
import com.cartati.merchant.customer.dto.LoginRequest;
import com.cartati.merchant.customer.dto.RegisterRequest;
import com.cartati.merchant.security.ShopTokenService;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;

@ExtendWith(MockitoExtension.class)
class CustomerAuthServiceTest {

    @Mock CustomerRepository customers;
    @Mock ShopTokenService tokens;
    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private CustomerAuthService service;

    @BeforeEach
    void setUp() {
        service = new CustomerAuthService(customers, encoder, tokens);
    }

    private Customer sara() {
        return new Customer("Sara Alami", "sara@example.com", encoder.encode("motdepasse1"));
    }

    private void tokenIssued() {
        when(tokens.issue(any())).thenReturn(new ShopTokenService.IssuedToken("jwt", Instant.now().plusSeconds(3600)));
    }

    @Test
    void inscription_normalise_email_hache_le_mot_de_passe_et_renvoie_un_jwt() {
        when(customers.existsByEmail("sara@example.com")).thenReturn(false);
        tokenIssued();

        AuthResponse res = service.register(new RegisterRequest(" Sara Alami ", " Sara@Example.COM ", "motdepasse1"));

        ArgumentCaptor<Customer> saved = ArgumentCaptor.forClass(Customer.class);
        verify(customers).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getEmail()).isEqualTo("sara@example.com");
        assertThat(saved.getValue().getFullName()).isEqualTo("Sara Alami");
        assertThat(saved.getValue().getPasswordHash()).startsWith("$2");
        assertThat(encoder.matches("motdepasse1", saved.getValue().getPasswordHash())).isTrue();
        assertThat(res.token()).isEqualTo("jwt");
        verify(tokens).issue(saved.getValue().getId());
    }

    @Test
    void inscription_email_deja_pris_donne_409() {
        when(customers.existsByEmail("sara@example.com")).thenReturn(true);

        assertThatThrownBy(() -> service.register(new RegisterRequest("Sara", "sara@example.com", "motdepasse1")))
                .isInstanceOf(EmailAlreadyUsedException.class);
        verify(customers, never()).saveAndFlush(any());
    }

    @Test
    void connexion_ok_remet_le_compteur_a_zero() {
        Customer c = sara();
        c.registerFailedLogin(Instant.now());
        when(customers.findByEmail("sara@example.com")).thenReturn(Optional.of(c));
        tokenIssued();

        AuthResponse res = service.login(new LoginRequest("SARA@example.com", "motdepasse1"));

        assertThat(res.customer().id()).isEqualTo(c.getId());
        assertThat(c.getFailedLoginAttempts()).isZero();
    }

    @Test
    void email_inconnu_et_mauvais_mot_de_passe_donnent_la_meme_erreur() {
        when(customers.findByEmail("sara@example.com")).thenReturn(Optional.of(sara()));
        when(customers.findByEmail("inconnu@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.login(new LoginRequest("sara@example.com", "faux12345")))
                .isInstanceOf(InvalidCredentialsException.class);
        assertThatThrownBy(() -> service.login(new LoginRequest("inconnu@example.com", "motdepasse1")))
                .isInstanceOf(InvalidCredentialsException.class);
        verify(tokens, never()).issue(any());
    }

    @Test
    void cinq_echecs_bloquent_le_compte_meme_avec_le_bon_mot_de_passe_ensuite() {
        Customer c = sara();
        when(customers.findByEmail("sara@example.com")).thenReturn(Optional.of(c));

        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> service.login(new LoginRequest("sara@example.com", "faux12345")))
                    .isInstanceOf(InvalidCredentialsException.class);
        }
        assertThat(c.isLocked(Instant.now())).isTrue();
        assertThatThrownBy(() -> service.login(new LoginRequest("sara@example.com", "motdepasse1")))
                .isInstanceOf(AccountLockedException.class);
        verify(tokens, never()).issue(any());
    }

    @Test
    void blocage_leve_apres_15_minutes() {
        Customer c = sara();
        Instant t0 = Instant.now();
        for (int i = 0; i < 5; i++) {
            c.registerFailedLogin(t0);
        }
        assertThat(c.isLocked(t0.plusSeconds(14 * 60))).isTrue();
        assertThat(c.isLocked(t0.plusSeconds(15 * 60))).isFalse();
    }

    @Test
    void deconnexion_revoque_le_jeton() {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "HS256").subject(UUID.randomUUID().toString())
                .jti("jti-1").expiresAt(Instant.now().plusSeconds(60)).build();

        service.logout(jwt);

        verify(tokens).revoke(jwt);
    }

    @Test
    void sujet_invalide_donne_401() {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "HS256").subject("pas-un-uuid").build();
        assertThatThrownBy(() -> CustomerAuthService.customerId(jwt)).isInstanceOf(UnauthenticatedException.class);
    }

    @Test
    void toString_sans_mot_de_passe_ni_jeton() {
        assertThat(new RegisterRequest("Sara", "s@e.com", "secret123").toString()).doesNotContain("secret123");
        assertThat(new LoginRequest("s@e.com", "secret123").toString()).doesNotContain("secret123");
        assertThat(new AuthResponse("jwt-secret", Instant.now(), null).toString()).doesNotContain("jwt-secret");
    }
}
