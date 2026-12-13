package com.cartati.merchant.masking;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PanMaskerTest {

    @Test
    void masqueUnPanEnGardant6PremiersEt4Derniers() {
        assertThat(PanMasker.mask("4970101234567890")).isEqualTo("497010******7890");
    }

    @Test
    void ignoreLesEspacesEtTirets() {
        assertThat(PanMasker.mask("4970 1012 3456 7890")).isEqualTo("497010******7890");
        assertThat(PanMasker.mask("4970-1012-3456-7890")).isEqualTo("497010******7890");
    }

    @Test
    void gereLesLongueursDe13a19() {
        assertThat(PanMasker.mask("4970101234567")).isEqualTo("497010***4567");
        assertThat(PanMasker.mask("4970101234567890123")).isEqualTo("497010*********0123");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "1234", "497010123456", "49701012345678901234", "4970abcd34567890"})
    void masqueEntierementUneValeurQuiNestPasUnPan(String value) {
        assertThat(PanMasker.mask(value)).isEqualTo("***");
    }

    @Test
    void nullResteNull() {
        assertThat(PanMasker.mask(null)).isNull();
        assertThat(PanMasker.maskSensitive(null)).isNull();
    }

    @Test
    void affichageEcranMontreSeulementLes4Derniers() {
        assertThat(PanMasker.maskForDisplay("4970101234567890")).isEqualTo("**** **** **** 7890");
    }

    @Test
    void masqueLesPanDansUnTexteLibre() {
        String log = "Paiement carte 4970101234567890 de 12550 centimes";
        assertThat(PanMasker.maskSensitive(log))
                .isEqualTo("Paiement carte 497010******7890 de 12550 centimes")
                .doesNotContain("4970101234567890");
    }

    @Test
    void masqueCvvOtpEtCryptogrammeDansDuJson() {
        String json = "{\"pan\":\"4970101234567890\",\"cvv\":\"123\",\"otp\": \"482913\",\"cryptogram\":\"A1B2C3D4E5F6\"}";
        String masked = PanMasker.maskSensitive(json);
        assertThat(masked)
                .contains("\"pan\":\"497010******7890\"")
                .contains("\"cvv\":\"***\"")
                .contains("\"otp\": \"***\"")
                .contains("\"cryptogram\":\"***\"")
                .doesNotContain("123\"")
                .doesNotContain("482913")
                .doesNotContain("A1B2C3D4E5F6");
    }

    @Test
    void masqueCvvEtOtpEnCleValeur() {
        assertThat(PanMasker.maskSensitive("CardData[cvv=123, otp=482913]"))
                .isEqualTo("CardData[cvv=***, otp=***]");
        assertThat(PanMasker.maskSensitive("OTP: 482913 reçu")).isEqualTo("OTP: *** reçu");
    }

    @Test
    void neTouchePasAuxIdentifiantsEtMontants() {
        String log = "transactionId=3f6c1a52-8e4b-4d1f-9a7e-2b5c6d7e8f90 amount=12550 merchant=M-0001";
        assertThat(PanMasker.maskSensitive(log)).isEqualTo(log);
    }
}
