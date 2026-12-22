package com.seasonplan.pollen.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class PollenDemandReceiptMigrationTest {
  @Test
  void forwardMigrationChangesOnlyQuantityCheckAndIsIncluded() throws Exception {
    Path changes = Path.of("src/main/resources/db/changelog/changes");
    String original =
        Files.readString(changes.resolve("039-pollen-resource-evidence.sql")).replace("\r\n", "\n");
    String oldCheck =
        original.substring(original.indexOf("check (((evidence#>>"), original.indexOf("\n);"));
    String newCheck =
        oldCheck.replace(
            "(evidence#>>'{estimate,grams}')::integer > 0",
            "jsonb_typeof(evidence#>'{estimate,grams}') = 'number' and "
                + "(evidence#>>'{estimate,grams}')::numeric > 0\n        and "
                + "(evidence#>>'{estimate,grams}')::numeric = "
                + "trunc((evidence#>>'{estimate,grams}')::numeric, 3)");
    String migration =
        Files.readString(changes.resolve("047-pollen-demand-decimal.sql")).replace("\r\n", "\n");
    assertThat(migration).contains("drop constraint pollen_demand_receipts_check", newCheck);
    assertThat(migration.toLowerCase())
        .doesNotContain("trigger", "grant", "revoke", "pollen_operations");
    assertThat(
            Files.readString(Path.of("src/main/resources/db/changelog/db.changelog-master.yaml")))
        .contains("db/changelog/changes/047-pollen-demand-decimal.sql");
  }
}
