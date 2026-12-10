package com.example.payment.inbox;

import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Интеграционный тест на реальном PostgreSQL (Testcontainers):
 * схема накатывается из schema.sql, дедуп идемпотентности работает на уровне SQL
 * - повторный INSERT с тем же ключом не создаёт вторую запись.
 */
@Testcontainers
class InboxFlowIT {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    @Test
    void schemaAppliesAndDedupWorks() throws Exception {
        PGSimpleDataSource ds = new PGSimpleDataSource();
        ds.setURL(POSTGRES.getJdbcUrl());
        ds.setUser(POSTGRES.getUsername());
        ds.setPassword(POSTGRES.getPassword());

        String schema = Files.readString(Path.of("src/main/resources/schema.sql"));
        try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
            st.execute(schema);
            st.execute("INSERT INTO payment_inbox (request_id, tenant_id, payload, status, created_at, updated_at) "
                    + "VALUES ('k1', 't1', '{}', 'PENDING', now(), now())");
            st.execute("INSERT INTO payment_inbox (request_id, tenant_id, payload, status, created_at, updated_at) "
                    + "VALUES ('k1', 't1', '{}', 'PENDING', now(), now()) ON CONFLICT (request_id) DO NOTHING");
            ResultSet rs = st.executeQuery("SELECT count(*) FROM payment_inbox WHERE request_id = 'k1'");
            rs.next();
            assertEquals(1, rs.getInt(1), "дедуп: вторая вставка не должна создать запись");
        }
    }
}
