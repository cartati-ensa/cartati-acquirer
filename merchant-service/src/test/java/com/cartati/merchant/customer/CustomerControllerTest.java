package com.cartati.merchant.customer;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cartati.merchant.customer.dto.AuthResponse;
import com.cartati.merchant.customer.dto.CustomerResponse;
import com.cartati.merchant.security.RevokedTokenRepository;
import com.cartati.merchant.security.SecurityConfig;
import com.cartati.merchant.transaction.TransactionService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(CustomerController.class)
@Import(SecurityConfig.class)
class CustomerControllerTest {

    @Autowired MockMvc mockMvc;
    @MockBean CustomerAuthService auth;
    @MockBean TransactionService transactions;
    @MockBean RevokedTokenRepository revokedTokens;

    private static final UUID ID = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final CustomerResponse SARA = new CustomerResponse(ID, "Sara Alami", "sara@example.com");
    private static final String REGISTER = "/api/shop/auth/register";

    private static org.springframework.test.web.servlet.request.RequestPostProcessor client() {
        return jwt().jwt(j -> j.subject(ID.toString())).authorities(new SimpleGrantedAuthority("SCOPE_customer"));
    }

    private static String registerJson(String password) {
        return "{\"fullName\":\"Sara Alami\",\"email\":\"sara@example.com\",\"password\":\"" + password + "\"}";
    }

    @Test
    void inscription_sans_jeton_201() throws Exception {
        when(auth.register(any())).thenReturn(new AuthResponse("jwt", Instant.now(), SARA));

        mockMvc.perform(post(REGISTER).contentType(MediaType.APPLICATION_JSON).content(registerJson("motdepasse1")))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.token").value("jwt"))
            .andExpect(jsonPath("$.customer.email").value("sara@example.com"))
            .andExpect(jsonPath("$.customer.passwordHash").doesNotExist());
    }

    @Test
    void mot_de_passe_trop_court_ou_sans_chiffre_400() throws Exception {
        mockMvc.perform(post(REGISTER).contentType(MediaType.APPLICATION_JSON).content(registerJson("court1")))
            .andExpect(status().isBadRequest());
        mockMvc.perform(post(REGISTER).contentType(MediaType.APPLICATION_JSON).content(registerJson("seulementdeslettres")))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(auth);
    }

    @Test
    void email_invalide_400() throws Exception {
        mockMvc.perform(post(REGISTER).contentType(MediaType.APPLICATION_JSON)
                .content("{\"fullName\":\"Sara\",\"email\":\"pas-un-email\",\"password\":\"motdepasse1\"}"))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(auth);
    }

    @Test
    void email_deja_pris_409() throws Exception {
        when(auth.register(any())).thenThrow(new EmailAlreadyUsedException());

        mockMvc.perform(post(REGISTER).contentType(MediaType.APPLICATION_JSON).content(registerJson("motdepasse1")))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_USED"));
    }

    @Test
    void connexion_refusee_401_et_compte_bloque_423() throws Exception {
        when(auth.login(any())).thenThrow(new InvalidCredentialsException()).thenThrow(new AccountLockedException());
        String body = "{\"email\":\"sara@example.com\",\"password\":\"faux12345\"}";

        mockMvc.perform(post("/api/shop/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        mockMvc.perform(post("/api/shop/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isLocked())
            .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));
    }

    @Test
    void connexion_avec_un_vieux_jeton_invalide_reste_possible() throws Exception {
        when(auth.login(any())).thenReturn(new AuthResponse("jwt", Instant.now(), SARA));

        mockMvc.perform(post("/api/shop/auth/login").header("Authorization", "Bearer vieux.jeton.invalide")
                .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"sara@example.com\",\"password\":\"motdepasse1\"}"))
            .andExpect(status().isOk());
    }

    @Test
    void routes_client_sans_jeton_401_au_format_probleme() throws Exception {
        mockMvc.perform(get("/api/shop/orders"))
            .andExpect(status().isUnauthorized())
            .andExpect(header().string("WWW-Authenticate", "Bearer"))
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mockMvc.perform(get("/api/shop/auth/me")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/shop/auth/logout")).andExpect(status().isUnauthorized());
        verifyNoInteractions(transactions);
    }

    @Test
    void jeton_invalide_401() throws Exception {
        mockMvc.perform(get("/api/shop/orders").header("Authorization", "Bearer pas.un.jwt"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void jeton_sans_le_scope_client_403() throws Exception {
        mockMvc.perform(get("/api/shop/orders").with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_admin"))))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void commandes_du_client_du_jeton() throws Exception {
        when(transactions.findByCustomer(ID)).thenReturn(List.of());

        mockMvc.perform(get("/api/shop/orders").with(client()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$").isArray());
    }

    @Test
    void deconnexion_204() throws Exception {
        mockMvc.perform(post("/api/shop/auth/logout").with(client())).andExpect(status().isNoContent());
    }

    @Test
    void chemin_inconnu_refuse() throws Exception {
        mockMvc.perform(get("/api/shop/admin").with(client())).andExpect(status().isNotFound());
        mockMvc.perform(get("/autre")).andExpect(status().isUnauthorized());
    }
}
