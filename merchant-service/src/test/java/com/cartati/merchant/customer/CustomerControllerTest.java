package com.cartati.merchant.customer;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cartati.merchant.customer.dto.AuthResponse;
import com.cartati.merchant.customer.dto.CustomerResponse;
import com.cartati.merchant.transaction.TransactionService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(CustomerController.class)
class CustomerControllerTest {

    @Autowired MockMvc mockMvc;
    @MockBean CustomerAuthService auth;
    @MockBean TransactionService transactions;

    private static final UUID ID = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final CustomerResponse SARA = new CustomerResponse(ID, "Sara Alami", "sara@example.com");

    @Test
    void inscription_201_avec_jeton() throws Exception {
        when(auth.register(any())).thenReturn(new AuthResponse("tok", SARA));

        mockMvc.perform(post("/api/shop/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"fullName\":\"Sara Alami\",\"email\":\"sara@example.com\",\"password\":\"motdepasse1\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.token").value("tok"))
            .andExpect(jsonPath("$.customer.email").value("sara@example.com"))
            .andExpect(jsonPath("$.customer.passwordHash").doesNotExist());
    }

    @Test
    void inscription_mot_de_passe_trop_court_400() throws Exception {
        mockMvc.perform(post("/api/shop/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"fullName\":\"Sara\",\"email\":\"sara@example.com\",\"password\":\"court\"}"))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(auth);
    }

    @Test
    void inscription_email_invalide_400() throws Exception {
        mockMvc.perform(post("/api/shop/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"fullName\":\"Sara\",\"email\":\"pas-un-email\",\"password\":\"motdepasse1\"}"))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(auth);
    }

    @Test
    void inscription_email_deja_pris_409() throws Exception {
        when(auth.register(any())).thenThrow(new EmailAlreadyUsedException());

        mockMvc.perform(post("/api/shop/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"fullName\":\"Sara\",\"email\":\"sara@example.com\",\"password\":\"motdepasse1\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_USED"));
    }

    @Test
    void connexion_refusee_401() throws Exception {
        when(auth.login(any())).thenThrow(new InvalidCredentialsException());

        mockMvc.perform(post("/api/shop/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"sara@example.com\",\"password\":\"faux\"}"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void me_sans_jeton_401() throws Exception {
        when(auth.authenticate(null)).thenThrow(new UnauthenticatedException());

        mockMvc.perform(get("/api/shop/auth/me"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void commandes_du_client_connecte() throws Exception {
        Customer c = new Customer("Sara Alami", "sara@example.com", "hash");
        when(auth.authenticate("Bearer tok")).thenReturn(c);
        when(transactions.findByCustomer(c.getId())).thenReturn(List.of());

        mockMvc.perform(get("/api/shop/orders").header("Authorization", "Bearer tok"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$").isArray());
    }
}
