package com.bankati.user.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RoleCheckConstraintUpdaterTest {

    @Test
    void la_contrainte_couvre_tous_les_roles_dont_MERCHANT() {
        assertThat(RoleCheckConstraintUpdater.allowedValues())
                .isEqualTo("'ADMIN', 'AGENT', 'CLIENT', 'MERCHANT'");
    }
}
