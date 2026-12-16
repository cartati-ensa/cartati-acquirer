package com.cartati.merchant.money;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void centimes_vers_dirhams_et_retour_sans_perte() {
        assertThat(Money.fromCents(1500)).isEqualByComparingTo("15.00");
        assertThat(Money.fromCents(1).scale()).isEqualTo(2);
        assertThat(Money.toCents(new BigDecimal("15.00"))).isEqualTo(1500L);
        assertThat(Money.toCents(new BigDecimal("15.5"))).isEqualTo(1550L);
        assertThat(Money.toCents(Money.fromCents(Long.MAX_VALUE / 1000))).isEqualTo(Long.MAX_VALUE / 1000);
    }

    @Test
    void piege_0_1_plus_0_2_reste_exact() {
        BigDecimal sum = Money.fromCents(10).add(Money.fromCents(20));
        assertThat(Money.toCents(sum)).isEqualTo(30L);
    }

    @Test
    void plus_de_deux_decimales_refuse_sans_arrondir() {
        assertThatThrownBy(() -> Money.toCents(new BigDecimal("15.005"))).isInstanceOf(ArithmeticException.class);
    }

    @Test
    void comparaison_independante_de_l_echelle() {
        assertThat(Money.same(new BigDecimal("15.0"), new BigDecimal("15.00"))).isTrue();
        assertThat(Money.same(new BigDecimal("15.01"), new BigDecimal("15.00"))).isFalse();
    }
}
