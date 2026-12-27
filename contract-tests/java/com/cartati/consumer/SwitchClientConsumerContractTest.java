package com.cartati.consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.cartati.merchant.client.CancelReason;
import com.cartati.merchant.client.SwitchClient;
import com.cartati.merchant.client.dto.SwitchRefundResponse;
import com.cartati.merchant.client.dto.SwitchRequest;
import com.cartati.merchant.client.dto.SwitchResponse;
import com.cartati.merchant.metrics.PaymentMetrics;
import com.cartati.merchant.transaction.TransactionRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.contract.stubrunner.StubFinder;
import org.springframework.cloud.contract.stubrunner.spring.AutoConfigureStubRunner;
import org.springframework.cloud.contract.stubrunner.spring.StubRunnerProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Tests de contrat CONSOMMATEUR A -> B (CFL-25, lot 4B).
 *
 * <p>On exerce le <em>vrai</em> {@link SwitchClient} de production, construit via son
 * <b>constructeur public</b> {@code (RestClient.Builder, switchUrl, timeoutMs)} avec le
 * {@code RestClient.Builder} <b>auto-configure par Spring Boot</b> (convertisseurs HTTP et
 * {@code ObjectMapper} de Boot : dates ISO-8601 UTC). On ne mocke ni {@link SwitchClient} ni
 * {@code RestClient} ; on n'ecrit aucun mapping WireMock a la main ; on ne demarre ni le switch B
 * reel, ni Eureka, ni PostgreSQL.
 *
 * <p>Les stubs WireMock <b>reellement generes par le switch B</b>
 * ({@code com.cartati:switch-service:0.1.0-SNAPSHOT:stubs}) sont rejoues par Spring Cloud Contract
 * <b>Stub Runner</b> en mode <b>LOCAL</b> sur <b>port dynamique</b>. L'URL du serveur WireMock est
 * obtenue via {@link StubFinder#findStubUrl(String, String)} puis passee comme {@code switchUrl} au
 * client de production. L'absence de stubs fait echouer le contexte Spring (aucun skip ni fallback).
 *
 * <p>Ce qui est verifie ici est le <b>contrat HTTP</b> (forme de la requete emise par le client et
 * interpretation de la reponse) contre les trois stubs existants de {@code POST
 * /api/v1/authorizations}. Ces tests ne valident ni le parcours metier complet A, ni un switch/
 * emetteur reel, ni la decouverte Eureka de production.
 *
 * <p><b>Isolation du contexte.</b> {@link ConsumerContractTestConfig} est une {@code @Configuration}
 * <em>primaire</em> passee via {@code classes} : cela empeche {@code @SpringBootTest} de rechercher
 * {@code MerchantServiceApplication}, qui n'est donc pas chargee (ni controleurs, ni services metier,
 * ni JPA, ni PostgreSQL). Ce test vit dans le package {@code com.cartati.consumer}, hors du package de
 * balayage de l'application ({@code com.cartati.merchant}) : la config ne peut donc pas etre detectee
 * accidentellement par les autres tests Spring du module.
 *
 * <p>Les donnees utilisees sont <b>exclusivement fictives</b> (PAN fictif de BIN 400000, CVV fictif).
 * Les horodatages de fixtures sont deterministes (fixes dans les contrats B) meme s'ils sont
 * anterieurs a la date d'execution.
 */
@SpringBootTest(
        classes = SwitchClientConsumerContractTest.ConsumerContractTestConfig.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "eureka.client.enabled=false",
                "spring.cloud.service-registry.auto-registration.enabled=false"
        })
@AutoConfigureStubRunner(
        ids = "com.cartati:switch-service:0.1.0-SNAPSHOT:stubs",
        stubsMode = StubRunnerProperties.StubsMode.LOCAL)
class SwitchClientConsumerContractTest {

    // Coordonnees du stub, telles que resolues par Stub Runner (groupId + artifactId du JAR de stubs).
    private static final String STUB_GROUP_ID = "com.cartati";
    private static final String STUB_ARTIFACT_ID = "switch-service";

    // Valeurs EXACTES attendues par les mappings du switch B (donnees fictives, BIN 400000).
    private static final long AMOUNT = 12550L;
    private static final String CURRENCY = "MAD";
    private static final String CHANNEL = "ECOMMERCE";
    private static final Instant REQUESTED_AT = Instant.parse("2026-12-14T10:15:30Z");
    private static final Instant RESPONDED_AT = Instant.parse("2026-12-14T10:15:31Z");
    private static final String MASKED_PAN = "400000******7899";

    // transactionId EXACTS attendus par chaque stub (correle a l'en-tete X-Transaction-Id).
    private static final String APPROVED_ID = "3f6c1a52-8e4b-4d1f-9a7e-2b5c6d7e8f90";
    private static final String DECLINED_ID = "5c2e9b74-1a3d-4f6b-8e2c-9d7a4b1f0c3e";
    private static final String OTP_PENDING_ID = "7a1d9c3e-0b2f-4e6a-8d5c-1f2e3a4b5c6d";
    // CFL-70 : capture (stub capture_captured.yml du switch).
    private static final String CAPTURED_ID = "9b8e7d6c-5a4b-4c3d-8e2f-1a0b9c8d7e6f";
    // CFL-58 : annulation et remboursement (stubs cancel_cancelled.yml et refund_partial.yml du switch).
    private static final String CANCELLED_ID = "4b7e9c2d-5f1a-4d6c-8b3e-0a9d8c7b6e5f";
    private static final String REFUNDED_ID = "6d9f1b3c-7a2e-4f8d-9c5b-1e0f2a3b4c5d";
    private static final String REFUND_ID = "8e1a3c5d-9b4f-4a7e-8d6c-3f2b1a0c9d8e";

    @Autowired
    private StubFinder stubFinder;

    // RestClient.Builder auto-configure par Spring Boot (convertisseurs/ObjectMapper de Boot).
    @Autowired
    private RestClient.Builder restClientBuilder;

    // Le vrai client de production, construit sur l'URL dynamique du stub B.
    private SwitchClient switchClient;

    @BeforeEach
    void setUp() {
        // URL du serveur WireMock demarre par Stub Runner (port dynamique).
        String switchUrl = stubFinder.findStubUrl(STUB_GROUP_ID, STUB_ARTIFACT_ID).toString();
        // On clone le builder fourni avant de le passer au constructeur de production : SwitchClient
        // mute le builder (requestFactory + baseUrl), on evite ainsi de polluer le bean partage tout
        // en conservant la configuration Boot/Jackson (serialisation ISO des Instant).
        PaymentMetrics paymentMetrics = new PaymentMetrics(
                new SimpleMeterRegistry(),
                mock(TransactionRepository.class));
        switchClient = new SwitchClient(restClientBuilder.clone(), switchUrl, 5000, paymentMetrics);
    }

    private static SwitchRequest requestFor(String transactionId) {
        return new SwitchRequest(
                transactionId,
                AMOUNT,
                CURRENCY,
                CHANNEL,
                new SwitchRequest.CardData("4000001234567899", 9, 2028, "123"),
                new SwitchRequest.MerchantData("M-0001", "Boutique Demo CARTATI", "WEB-01", "5411", "MA"),
                REQUESTED_AT);
    }

    /** Verifications communes aux scenarios : enveloppe de reponse conservee a l'identique. */
    private static void assertCommon(SwitchResponse response, String transactionId) {
        assertThat(response).isNotNull();
        assertThat(response.transactionId()).isEqualTo(transactionId);
        assertThat(response.amount()).isEqualTo(AMOUNT);
        assertThat(response.currency()).isEqualTo(CURRENCY);
        assertThat(response.maskedPan()).isEqualTo(MASKED_PAN);
        // Deserialisation de la date ISO-8601 UTC en Instant (egalite de valeur).
        assertThat(response.respondedAt()).isEqualTo(RESPONDED_AT);
        // message est absent des stubs -> doit rester null (pas de valeur inventee).
        assertThat(response.message()).isNull();
    }

    /** Scenario 1 : autorisation acceptee (HTTP 200, AUTORISEE). */
    @Test
    void autorisation_acceptee_est_correctement_deserialisee() {
        SwitchResponse response = switchClient.authorize(requestFor(APPROVED_ID));

        assertCommon(response, APPROVED_ID);
        assertThat(response.status()).isEqualTo("AUTORISEE");
        assertThat(response.authorizationCode()).isEqualTo("A1B2C3");
        assertThat(response.declineCode()).isNull();
        assertThat(response.otpRequired()).isFalse();
        assertThat(response.otpExpiresAt()).isNull();
    }

    /** Scenario 2 : refus metier (HTTP 200, REFUSEE + declineCode) — pas une erreur HTTP. */
    @Test
    void refus_metier_est_une_reponse_200_pas_une_exception_http() {
        SwitchResponse response = switchClient.authorize(requestFor(DECLINED_ID));

        assertCommon(response, DECLINED_ID);
        assertThat(response.status()).isEqualTo("REFUSEE");
        assertThat(response.declineCode()).isEqualTo("SOLDE_INSUFFISANT");
        assertThat(response.authorizationCode()).isNull();
        assertThat(response.otpRequired()).isFalse();
        assertThat(response.otpExpiresAt()).isNull();
    }

    /** Scenario 3 : OTP requis (HTTP 200, EN_ATTENTE, otpRequired=true, otpExpiresAt renseigne). */
    @Test
    void attente_otp_est_correctement_deserialisee() {
        SwitchResponse response = switchClient.authorize(requestFor(OTP_PENDING_ID));

        assertCommon(response, OTP_PENDING_ID);
        assertThat(response.status()).isEqualTo("EN_ATTENTE");
        assertThat(response.otpRequired()).isTrue();
        assertThat(response.otpExpiresAt()).isEqualTo(Instant.parse("2026-12-14T10:20:31Z"));
        assertThat(response.authorizationCode()).isNull();
        assertThat(response.declineCode()).isNull();
    }

    /**
     * Scenario 4 (CFL-70) : capture totale. Le vrai {@link SwitchClient#capture} envoie le chemin,
     * l'en-tete X-Transaction-Id et le corps {"amount": centimes} exacts attendus par le stub ; la
     * reponse CAPTUREE conserve montant, devise, PAN masque et horodatage.
     */
    @Test
    void capture_totale_est_correctement_deserialisee() {
        SwitchResponse response = switchClient.capture(CAPTURED_ID, AMOUNT);

        assertCommon(response, CAPTURED_ID);
        assertThat(response.status()).isEqualTo("CAPTUREE");
        assertThat(response.otpRequired()).isFalse();
        assertThat(response.declineCode()).isNull();
    }

    /** Scenario 5 (CFL-58) : annulation par le commercant, corps {"reason": "MERCHANT_CANCEL"} attendu par le stub. */
    @Test
    void annulation_commercant_est_correctement_deserialisee() {
        SwitchResponse response = switchClient.cancel(CANCELLED_ID, CancelReason.MERCHANT_CANCEL);

        assertCommon(response, CANCELLED_ID);
        assertThat(response.status()).isEqualTo("ANNULEE");
        assertThat(response.otpRequired()).isFalse();
        assertThat(response.declineCode()).isNull();
    }

    /** Scenario 6 (CFL-58) : remboursement partiel, la transaction reste CAPTUREE et le cumul est renvoye. */
    @Test
    void remboursement_partiel_est_correctement_deserialise() {
        SwitchRefundResponse response = switchClient.refund(REFUNDED_ID, REFUND_ID, 5000L);

        assertThat(response).isNotNull();
        assertThat(response.transactionId()).isEqualTo(REFUNDED_ID);
        assertThat(response.refundId()).isEqualTo(REFUND_ID);
        assertThat(response.refundStatus()).isEqualTo("ACCEPTE");
        assertThat(response.declineCode()).isNull();
        assertThat(response.amount()).isEqualTo(5000L);
        assertThat(response.transactionStatus()).isEqualTo("CAPTUREE");
        assertThat(response.refundedAmount()).isEqualTo(5000L);
        assertThat(response.respondedAt()).isEqualTo(RESPONDED_AT);
    }

    /**
     * Contexte minimal et isole : {@code @EnableAutoConfiguration} active le {@code RestClient.Builder}
     * de Boot (via {@code RestClientAutoConfiguration}), l'integration Stub Runner et Jackson ;
     * DataSource/JPA sont exclues ; Eureka est desactive par propriete. En tant que
     * {@code @Configuration} primaire fournie via {@code classes}, elle empeche le chargement de
     * {@code MerchantServiceApplication}. Aucun bean de production supplementaire n'est requis : le
     * client est construit par le test via le constructeur public de {@link SwitchClient}.
     */
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration(exclude = {
            DataSourceAutoConfiguration.class,
            DataSourceTransactionManagerAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            JpaRepositoriesAutoConfiguration.class
    })
    static class ConsumerContractTestConfig {
    }
}
