package com.prashant.field_service_platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.prashant.field_service_platform.support.AbstractPostgresIntegrationTest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** The real migrations apply cleanly to an empty database and produce the documented schema. */
class FlywayMigrationTest extends AbstractPostgresIntegrationTest {

  private static final int EXPECTED_TABLES = 25;
  private static final int EXPECTED_MIGRATIONS = 10;

  @Autowired private JdbcTemplate jdbc;

  @Test
  void allMigrationsApplyOnAnEmptyDatabase() {
    List<Boolean> results =
        jdbc.queryForList(
            "SELECT success FROM flyway_schema_history WHERE version IS NOT NULL", Boolean.class);

    assertThat(results).hasSize(EXPECTED_MIGRATIONS).containsOnly(true);
  }

  @Test
  void schemaContainsTheDocumentedTables() {
    Integer tables =
        jdbc.queryForObject(
            """
            SELECT count(*) FROM information_schema.tables
            WHERE table_schema = 'public' AND table_type = 'BASE TABLE'
              AND table_name <> 'flyway_schema_history'
            """,
            Integer.class);

    assertThat(tables).isEqualTo(EXPECTED_TABLES);
  }
}
