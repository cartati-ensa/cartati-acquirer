package com.bankati.user.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.bankati.user.domain.User;
import com.bankati.user.domain.Role;
import com.bankati.user.domain.UserStatus;
import com.bankati.user.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;



/**
 * Parcours complet dans le service :
 * connexion de l'administrateur initial, changement de mot de passe obligatoire,
 * création d'un agent, puis création d'un client par cet agent.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthFlowIntegrationTest {

    private static final String USER_ID = "X-User-Id";
    private static final String ADMIN_PHONE = "0600000000";
    private static final String ADMIN_INITIAL_PASSWORD = "Admin-Initial-2026";
    private static final String ADMIN_NEW_PASSWORD = "Admin-Nouveau-2026";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;
    @Test
    void account_is_blocked_after_five_failed_logins() throws Exception {

        String phone = "0611111111";
        String password = "Test-Password-2026";

        User user = User.create(
                phone,
                "Test",
                "Lockout",
                null,
                "TEST-CFL19-01",
                Role.CLIENT,
                passwordEncoder.encode(password),
                null
        );

        userRepository.save(user);

        // Cinq tentatives avec un mauvais mot de passe
        for (int i = 1; i <= 5; i++) {

            mvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                {"phoneNumber": "%s", "password": "incorrect"}
                                """.formatted(phone)))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code")
                            .value("INVALID_CREDENTIALS"));

            User updatedUser = userRepository
                    .findByPhoneNumber(phone)
                    .orElseThrow();

            assertThat(updatedUser.getFailedLoginAttempts())
                    .isEqualTo(i);

            assertThat(updatedUser.getStatus())
                    .isEqualTo(i == 5
                            ? UserStatus.BLOCKED
                            : UserStatus.ACTIVE);
        }

        // Même avec le bon mot de passe, la connexion est refusée
        mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"phoneNumber": "%s", "password": "%s"}
                            """.formatted(phone, password)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code")
                        .value("ACCOUNT_BLOCKED"));
    }
    @Test
    void successful_login_resets_failed_login_counter() throws Exception {

        String phone = "0622222222";
        String password = "Test-Password-2026";

        User user = User.create(
                phone,
                "Test",
                "Reset",
                null,
                "TEST-CFL19-02",
                Role.CLIENT,
                passwordEncoder.encode(password),
                null
        );

        userRepository.save(user);

        // Trois tentatives échouées
        for (int i = 0; i < 3; i++) {

            mvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                {"phoneNumber": "%s", "password": "incorrect"}
                                """.formatted(phone)))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code")
                            .value("INVALID_CREDENTIALS"));
        }

        User updatedUser = userRepository
                .findByPhoneNumber(phone)
                .orElseThrow();

        assertThat(updatedUser.getFailedLoginAttempts())
                .isEqualTo(3);

        // Connexion réussie
        login(phone, password);

        updatedUser = userRepository
                .findByPhoneNumber(phone)
                .orElseThrow();

        assertThat(updatedUser.getFailedLoginAttempts())
                .isZero();

        assertThat(updatedUser.getStatus())
                .isEqualTo(UserStatus.ACTIVE);

        // Un nouvel échec doit repartir de 1
        mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"phoneNumber": "%s", "password": "incorrect"}
                            """.formatted(phone)))
                .andExpect(status().isUnauthorized());

        updatedUser = userRepository
                .findByPhoneNumber(phone)
                .orElseThrow();

        assertThat(updatedUser.getFailedLoginAttempts())
                .isEqualTo(1);
    }

    @Test
    void full_onboarding_flow() throws Exception {
        // 1. Première connexion : seul le changement de mot de passe est autorisé
        JsonNode firstLogin = login(ADMIN_PHONE, ADMIN_INITIAL_PASSWORD);
        assertThat(firstLogin.get("passwordChangeRequired").asBoolean()).isTrue();
        String adminId = firstLogin.get("userId").asText();

        mvc.perform(get("/api/users/me").header(USER_ID, adminId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));

        // 2. Changement de mot de passe
        changePassword(adminId, ADMIN_INITIAL_PASSWORD, ADMIN_NEW_PASSWORD);

        // 3. L'administrateur a maintenant accès à son profil
        assertThat(login(ADMIN_PHONE, ADMIN_NEW_PASSWORD).get("passwordChangeRequired").asBoolean()).isFalse();
        mvc.perform(get("/api/users/me").header(USER_ID, adminId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));

        // 4. L'administrateur crée un agent
        JsonNode agent = createUser(adminId, "0612345678", "AGENT", "AA111111");
        String agentPhone = agent.get("user").get("phoneNumber").asText();
        String agentTempPassword = agent.get("temporaryPassword").asText();

        // 5. L'agent se connecte, change son mot de passe, puis crée un client
        String agentId = login(agentPhone, agentTempPassword).get("userId").asText();
        changePassword(agentId, agentTempPassword, "Agent-Nouveau-2026");

        createUser(agentId, "0698765432", "CLIENT", "BB222222");

        // 6. Un agent ne peut pas lister tous les utilisateurs
        mvc.perform(get("/api/users").header(USER_ID, agentId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN_OPERATION"));
    }

    @Test
    void wrong_password_is_rejected_with_a_stable_error_code() throws Exception {
        mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"phoneNumber": "0600000000", "password": "mauvais"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void request_without_user_id_is_rejected() throws Exception {
        mvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    private JsonNode login(String phone, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"phoneNumber": "%s", "password": "%s"}
                                """.formatted(phone, password)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private void changePassword(String userId, String current, String next) throws Exception {
        mvc.perform(post("/api/auth/change-password")
                        .header(USER_ID, userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword": "%s", "newPassword": "%s"}
                                """.formatted(current, next)))
                .andExpect(status().isNoContent());
    }

    private JsonNode createUser(String callerId, String phone, String role, String nationalId) throws Exception {
        MvcResult result = mvc.perform(post("/api/users")
                        .header(USER_ID, callerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"phoneNumber": "%s", "firstName": "Test", "lastName": "CardFlow",
                                 "nationalId": "%s", "role": "%s"}
                                """.formatted(phone, nationalId, role)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    /** CFL-19 : des essais envoyés en même temps comptent tous ; le 5e bloque le compte. */
    @Test
    void simultaneous_failed_logins_are_all_counted() throws Exception {
        String phone = "0622222233";
        userRepository.save(User.create(phone, "Test", "Parallele", null, "TEST-CFL19-03",
                Role.CLIENT, passwordEncoder.encode("Test-Password-2026"), null));

        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(5);
        try {
            java.util.concurrent.Callable<Integer> attempt = () -> mvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"phoneNumber\": \"" + phone + "\", \"password\": \"incorrect\"}"))
                    .andReturn().getResponse().getStatus();
            for (java.util.concurrent.Future<Integer> result : pool.invokeAll(java.util.Collections.nCopies(5, attempt))) {
                assertThat(result.get()).isEqualTo(401);
            }
        } finally {
            pool.shutdownNow();
        }

        User user = userRepository.findByPhoneNumber(phone).orElseThrow();
        assertThat(user.getFailedLoginAttempts()).isEqualTo(5);
        assertThat(user.getStatus()).isEqualTo(UserStatus.BLOCKED);
    }

    /** Espace Agence : l'agent retrouve un client, seul l'administrateur filtre la liste et débloque. */
    @Test
    void agency_search_and_unblock() throws Exception {
        String adminId = activeUser("0633000001", "Nadia", "Guichet", "TEST-AG-01", Role.ADMIN).toString();
        String agentId = activeUser("0633000002", "Omar", "Guichet", "TEST-AG-02", Role.AGENT).toString();
        User client = User.create("0633000003", "Yasmine", "Tazi", null, "TEST-AG-03", Role.CLIENT,
                passwordEncoder.encode("Test-Password-2026"), null);
        client.block();
        String clientId = userRepository.save(client).getId().toString();

        // Par nom (dans les deux sens) ou par téléphone ; un agent n'apparaît jamais dans les clients
        for (String text : new String[] {"yasmine t", "TAZI yas", "06 33 00 00 03"}) {
            mvc.perform(get("/api/users/clients").param("q", text).header(USER_ID, agentId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].id").value(clientId));
        }
        mvc.perform(get("/api/users/clients").param("q", "Guichet").header(USER_ID, agentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mvc.perform(get("/api/users").param("q", "tazi").param("status", "BLOCKED").param("role", "CLIENT")
                        .header(USER_ID, adminId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1));

        mvc.perform(patch("/api/users/" + clientId + "/unblock").header(USER_ID, agentId))
                .andExpect(status().isForbidden());
        mvc.perform(patch("/api/users/" + clientId + "/unblock").header(USER_ID, adminId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        login("0633000003", "Test-Password-2026");

        // Mot de passe oublié : le provisoire remplace l'ancien et doit être changé ; la session ouverte s'arrête
        mvc.perform(post("/api/users/" + clientId + "/reset-password").header(USER_ID, agentId))
                .andExpect(status().isForbidden());
        MvcResult reset = mvc.perform(post("/api/users/" + clientId + "/reset-password").header(USER_ID, adminId))
                .andExpect(status().isOk())
                .andReturn();
        String temporary = objectMapper.readTree(reset.getResponse().getContentAsString())
                .get("temporaryPassword").asText();
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phoneNumber\": \"0633000003\", \"password\": \"Test-Password-2026\"}"))
                .andExpect(status().isUnauthorized());
        assertThat(login("0633000003", temporary).get("passwordChangeRequired").asBoolean()).isTrue();
        mvc.perform(get("/api/users/me").header(USER_ID, clientId)).andExpect(status().isForbidden());

        // Un client n'a accès à rien de tout cela
        String otherClient = activeUser("0633000004", "Client", "Curieux", "TEST-AG-04", Role.CLIENT).toString();
        mvc.perform(get("/api/users/clients").param("q", "tazi").header(USER_ID, otherClient))
                .andExpect(status().isForbidden());
    }

    private java.util.UUID activeUser(String phone, String first, String last, String nationalId, Role role) {
        User user = User.create(phone, first, last, null, nationalId, role, "hash", null);
        user.changePassword("hash");
        return userRepository.save(user).getId();
    }
}
