package com.cartati.merchant.transaction;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TransactionStatusTest {

    @Test
    void enAttente_peutDevenirAutorisee_refusee_ou_annulee() {
        assertThat(TransactionStatus.EN_ATTENTE.canTransitionTo(TransactionStatus.AUTORISEE)).isTrue();
        assertThat(TransactionStatus.EN_ATTENTE.canTransitionTo(TransactionStatus.REFUSEE)).isTrue();
        assertThat(TransactionStatus.EN_ATTENTE.canTransitionTo(TransactionStatus.ANNULEE)).isTrue();
    }

    @Test
    void enAttente_ne_peut_pas_etre_capturee_directement() {
        assertThat(TransactionStatus.EN_ATTENTE.canTransitionTo(TransactionStatus.CAPTUREE)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = TransactionStatus.class, names = {"REFUSEE", "ANNULEE", "REMBOURSEE"})
    void statuts_finaux_ne_changent_plus(TransactionStatus finalStatus) {
        for (TransactionStatus next : TransactionStatus.values()) {
            assertThat(finalStatus.canTransitionTo(next)).isFalse();
        }
    }

    @Test
    void changeStatus_interdit_leve_une_exception() {
        Transaction t = new Transaction("M1", "CMD-001", com.cartati.merchant.money.Money.fromCents(1500), "MAD", "4111********1111");

        assertThatThrownBy(() -> t.changeStatus(TransactionStatus.REMBOURSEE, null))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("Transition interdite");
    }

    @Test
    void changeStatus_valide_met_a_jour_le_statut() {
        Transaction t = new Transaction("M1", "CMD-001", com.cartati.merchant.money.Money.fromCents(1500), "MAD", "4111********1111");

        t.changeStatus(TransactionStatus.REFUSEE, "SOLDE_INSUFFISANT");

        assertThat(t.getStatus()).isEqualTo(TransactionStatus.REFUSEE);
        assertThat(t.getRefusalCode()).isEqualTo("SOLDE_INSUFFISANT");
    }
}
