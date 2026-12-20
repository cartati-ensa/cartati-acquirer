package com.bankati.user.config;

import com.bankati.user.domain.Role;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * CFL-57 : Hibernate (ddl-auto=update) crée la contrainte CHECK de users.role à la création de la table,
 * avec les valeurs de l'enum à ce moment-là, et ne la met jamais à jour. Une base créée avant l'ajout de
 * MERCHANT refuserait donc tout commerçant. Au démarrage, sur PostgreSQL uniquement, on recrée la
 * contrainte à partir de l'enum {@link Role} actuel. Idempotent ; s'exécute avant {@link AdminInitializer}.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RoleCheckConstraintUpdater implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RoleCheckConstraintUpdater.class);

    private final DataSource dataSource;

    public RoleCheckConstraintUpdater(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** Valeurs autorisées, dans l'ordre de l'enum : 'ADMIN', 'AGENT', ... */
    static String allowedValues() {
        return Arrays.stream(Role.values())
                .map(role -> "'" + role.name() + "'")
                .collect(Collectors.joining(", "));
    }

    @Override
    public void run(ApplicationArguments args) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            if (!"PostgreSQL".equalsIgnoreCase(connection.getMetaData().getDatabaseProductName())) {
                return; // H2 (tests) : la table est recréée à chaque démarrage avec toutes les valeurs
            }
            try (Statement statement = connection.createStatement()) {
                statement.execute("ALTER TABLE IF EXISTS users DROP CONSTRAINT IF EXISTS users_role_check");
                statement.execute("ALTER TABLE IF EXISTS users ADD CONSTRAINT users_role_check CHECK (role IN ("
                        + allowedValues() + "))");
            }
            log.info("Contrainte users_role_check alignée sur les rôles : {}", allowedValues());
        }
    }
}
