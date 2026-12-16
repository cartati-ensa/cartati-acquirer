package com.cartati.merchant.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.cartati.merchant.customer.dto.AuthResponse;
import com.cartati.merchant.customer.dto.LoginRequest;
import com.cartati.merchant.customer.dto.RegisterRequest;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class CustomerAuthServiceTest {

    @Mock CustomerRepository customers;
    @Mock CustomerSessionRepository sessions;
    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private CustomerAuthService service;

    @BeforeEach
    void setUp() {
        service = new CustomerAuthService(customers, sessions, encoder);
    }

    private Customer existing() {
        return new Customer("Sara Alami", "sara@example.com", encoder.encode("motdepasse1"));
    }

    @Test
    void inscription_normalise_email_hache_le_mot_de_passe_et_ouvre_une_session() {
        when(customers.existsByEmail("sara@example.com")).thenReturn(false);

        AuthResponse res = service.register(new RegisterRequest(" Sara Alami ", " Sara@Example.COM ", "motdepasse1"));

        ArgumentCaptor<Customer> saved = ArgumentCaptor.forClass(Customer.class);
        verify(customers).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getEmail()).isEqualTo("sara@example.com");
        assertThat(saved.getValue().getFullName()).isEqualTo("Sara Alami");
        assertThat(saved.getValue().getPasswordHash()).isNotEqualTo("motdepasse1");
        assertThat(encoder.matches("motdepasse1", saved.getValue().getPasswordHash())).isTrue();

        ArgumentCaptor<CustomerSession> session = ArgumentCaptor.forClass(CustomerSession.class);
        verify(sessions).save(session.capture());
        assertThat(res.token()).isNotBlank();
        // seul le SHA-256 du jeton est stocké
        assertThat(session.getValue().getTokenHash()).isEqualTo(CustomerAuthService.sha256(res.token()));
        assertThat(session.getValue().getTokenHash()).isNotEqualTo(res.token());
    }

    @Test
    void inscription_email_deja_pris_donne_409() {
        when(customers.existsByEmail("sara@example.com")).thenReturn(true);

        assertThatThrownBy(() -> service.register(new RegisterRequest("Sara", "sara@example.com", "motdepasse1")))
                .isInstanceOf(EmailAlreadyUsedException.class);
        verify(customers, never()).saveAndFlush(any());
    }

    @Test
    void connexion_ok() {
        Customer c = existing();
        when(customers.findByEmail("sara@example.com")).thenReturn(Optional.of(c));

        AuthResponse res = service.login(new LoginRequest("SARA@example.com", "motdepasse1"));

        assertThat(res.customer().id()).isEqualTo(c.getId());
        verify(sessions).save(any());
    }

    @Test
    void connexion_mauvais_mot_de_passe_ou_email_inconnu_meme_erreur() {
        when(customers.findByEmail("sara@example.com")).thenReturn(Optional.of(existing()));
        when(customers.findByEmail("inconnu@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.login(new LoginRequest("sara@example.com", "faux")))
                .isInstanceOf(InvalidCredentialsException.class);
        assertThatThrownBy(() -> service.login(new LoginRequest("inconnu@example.com", "motdepasse1")))
                .isInstanceOf(InvalidCredentialsException.class);
        verify(sessions, never()).save(any());
    }

    @Test
    void jeton_valide_donne_le_client() {
        Customer c = existing();
        String hash = CustomerAuthService.sha256("abc");
        when(sessions.findById(hash)).thenReturn(Optional.of(
                new CustomerSession(hash, c.getId(), Instant.now().plusSeconds(60))));
        when(customers.findById(c.getId())).thenReturn(Optional.of(c));

        assertThat(service.authenticate("Bearer abc")).isSameAs(c);
    }

    @Test
    void jeton_expire_inconnu_ou_absent_donne_401() {
        Customer c = existing();
        String hash = CustomerAuthService.sha256("vieux");
        lenient().when(sessions.findById(hash)).thenReturn(Optional.of(
                new CustomerSession(hash, c.getId(), Instant.now().minusSeconds(1))));

        assertThatThrownBy(() -> service.authenticate("Bearer vieux")).isInstanceOf(UnauthenticatedException.class);
        assertThatThrownBy(() -> service.authenticate("Bearer inconnu")).isInstanceOf(UnauthenticatedException.class);
        assertThatThrownBy(() -> service.authenticate(null)).isInstanceOf(UnauthenticatedException.class);
        assertThatThrownBy(() -> service.authenticate("Basic abc")).isInstanceOf(UnauthenticatedException.class);
    }

    @Test
    void connexion_facultative_sans_entete_donne_vide() {
        assertThat(service.authenticateIfPresent(null)).isEmpty();
        assertThat(service.authenticateIfPresent("")).isEmpty();
    }

    @Test
    void connexion_facultative_avec_jeton_invalide_donne_401() {
        assertThatThrownBy(() -> service.authenticateIfPresent("Bearer inconnu"))
                .isInstanceOf(UnauthenticatedException.class);
    }

    @Test
    void deconnexion_supprime_la_session() {
        service.logout("Bearer abc");
        verify(sessions).deleteById(CustomerAuthService.sha256("abc"));
    }

    @Test
    void toString_des_requetes_sans_mot_de_passe() {
        assertThat(new RegisterRequest("Sara", "s@e.com", "secret123").toString()).doesNotContain("secret123");
        assertThat(new LoginRequest("s@e.com", "secret123").toString()).doesNotContain("secret123");
    }
}
