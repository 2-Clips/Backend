package com.eclipse.verification;

import org.junit.jupiter.api.Tag;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

@Tag("postgres-verification")
@Testcontainers
abstract class PostgresVerificationBase {
    @Container static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:15-alpine")
            .withDatabaseName("verification").withUsername("verification").withPassword("local-test-only");
    @org.junit.jupiter.api.BeforeAll static void defaults() {
        var defaults=new com.zaxxer.hikari.HikariConfig();defaults.setJdbcUrl("jdbc:postgresql://127.0.0.1:9/not-used");defaults.validate();
        System.out.println("HIKARI_LIBRARY_DEFAULTS maximumPoolSize="+defaults.getMaximumPoolSize()+" minimumIdle="+defaults.getMinimumIdle()+" connectionTimeoutMs="+defaults.getConnectionTimeout()+" autoCommit="+defaults.isAutoCommit());
    }
    PgHarness harness(int poolSize) { return new PgHarness(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword(), poolSize); }
}
