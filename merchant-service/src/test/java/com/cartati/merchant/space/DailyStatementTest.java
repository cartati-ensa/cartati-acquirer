package com.cartati.merchant.space;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cartati.merchant.client.SwitchClient;
import com.cartati.merchant.money.Money;
import com.cartati.merchant.transaction.Transaction;
import com.cartati.merchant.transaction.TransactionRepository;
import com.cartati.merchant.transaction.TransactionStatus;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** CFL-59 : relevé journalier du commerçant (totaux par statut, export CSV). */
@SpringBootTest
@AutoConfigureMockMvc
class DailyStatementTest {

    private static final String URL = "/api/transactions/daily-statement";
    private static final String DAY = "2026-12-20";

    @Autowired MockMvc mockMvc;
    @Autowired TransactionRepository transactions;
    @Autowired MerchantUserRepository merchantUsers;
    @MockBean SwitchClient switchClient;

    private final UUID merchantUser = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        transactions.deleteAll();
        merchantUsers.deleteAll();
        merchantUsers.save(new MerchantUser(merchantUser, "M-0001"));
    }

    private void save(String merchantId, long cents, Long capturedCents, long refundedCents, String createdAt) {
        Transaction t = new Transaction(merchantId, UUID.randomUUID().toString(), Money.fromCents(cents), "MAD",
                "400000******1396");
        t.applyDecision(TransactionStatus.AUTORISEE, null, false, "AUTH-1");
        if (capturedCents != null) {
            t.markCaptured(Money.fromCents(capturedCents));
        }
        if (refundedCents > 0) {
            t.confirmRefund(UUID.randomUUID().toString(), Money.fromCents(refundedCents));
        }
        ReflectionTestUtils.setField(t, "createdAt", Instant.parse(createdAt));
        transactions.save(t);
    }

    private void sampleDay() {
        save("M-0001", 1010, null, 0, DAY + "T08:00:00Z");       // autorisée : pas encore encaissée
        save("M-0001", 2020, 2020L, 0, DAY + "T09:00:00Z");      // capturée
        save("M-0001", 5000, 3000L, 1005, DAY + "T10:00:00Z");   // capture partielle, remboursement partiel
        save("M-0001", 4000, 4000L, 4000, DAY + "T11:00:00Z");   // remboursée en totalité
    }

    private MockHttpServletRequestBuilder as(String url, String role) {
        return get(url).header("X-User-Id", merchantUser).header("X-User-Role", role);
    }

    @Test
    void totaux_par_statut_encaisse_rembourse_et_net() throws Exception {
        sampleDay();
        mockMvc.perform(as(URL, "MERCHANT").param("date", DAY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.merchantId").value("M-0001"))
                .andExpect(jsonPath("$.date").value(DAY))
                .andExpect(jsonPath("$.totals.length()").value(TransactionStatus.values().length))
                .andExpect(jsonPath("$.totals[1].status").value("AUTORISEE"))
                .andExpect(jsonPath("$.totals[1].amountCents").value(1010))
                .andExpect(jsonPath("$.totals[2].count").value(0))
                .andExpect(jsonPath("$.totals[4].status").value("CAPTUREE"))
                .andExpect(jsonPath("$.totals[4].count").value(2))
                .andExpect(jsonPath("$.totals[4].amountCents").value(5020))
                .andExpect(jsonPath("$.totals[4].refundedCents").value(1005))
                .andExpect(jsonPath("$.totals[5].amountCents").value(4000))
                .andExpect(jsonPath("$.capturedCents").value(9020))
                .andExpect(jsonPath("$.refundedCents").value(5005))
                .andExpect(jsonPath("$.netCents").value(4015));
    }

    @Test
    void bornes_du_jour_en_UTC_et_autre_commercant_exclu() throws Exception {
        save("M-0001", 100, 100L, 0, "2026-12-19T23:59:59.999Z");
        save("M-0001", 200, 200L, 0, DAY + "T00:00:00Z");
        save("M-0001", 400, 400L, 0, DAY + "T23:59:59.999Z");
        save("M-0001", 800, 800L, 0, "2026-12-21T00:00:00Z");
        save("M-0002", 9900, 9900L, 0, DAY + "T12:00:00Z");
        mockMvc.perform(as(URL, "MERCHANT").param("date", DAY))
                .andExpect(jsonPath("$.capturedCents").value(600))
                .andExpect(jsonPath("$.totals[4].count").value(2));
    }

    @Test
    void sans_date_aujourd_hui_et_jour_vide_a_zero() throws Exception {
        String before = LocalDate.now(ZoneOffset.UTC).toString();
        String body = mockMvc.perform(as(URL, "MERCHANT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.netCents").value(0))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).containsAnyOf(before, LocalDate.now(ZoneOffset.UTC).toString());
    }

    @Test
    void export_csv() throws Exception {
        sampleDay();
        byte[] body = mockMvc.perform(as(URL + ".csv", "MERCHANT").param("date", DAY))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/csv;charset=UTF-8"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"releve-2026-12-20.csv\""))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(body, StandardCharsets.UTF_8)).isEqualTo(String.join("\r\n",
                "\uFEFFRelevé du (UTC);2026-12-20",
                "Commerçant;M-0001",
                "",
                "Statut;Nombre;Montant (MAD);Remboursé (MAD)",
                "EN_ATTENTE;0;0,00;0,00",
                "AUTORISEE;1;10,10;0,00",
                "REFUSEE;0;0,00;0,00",
                "ANNULEE;0;0,00;0,00",
                "CAPTUREE;2;50,20;10,05",
                "REMBOURSEE;1;40,00;40,00",
                "",
                "Encaissé (MAD);90,20",
                "Remboursé (MAD);50,05",
                "Net (MAD);40,15",
                ""));
    }

    @Test
    void acces_reserve_au_commercant() throws Exception {
        for (String url : new String[] {URL, URL + ".csv"}) {
            mockMvc.perform(get(url)).andExpect(status().isUnauthorized());
            mockMvc.perform(as(url, "CLIENT")).andExpect(status().isForbidden());
            mockMvc.perform(as(url, "MERCHANT").param("date", "20/12/2026")).andExpect(status().isBadRequest());
        }
    }
}
