package com.seasonplan.pollen.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class PollenReservationDecimalMigrationTest {
  @Test
  void forwardGuardsUseExactNumericGramsWithoutRewritingImmutableEvidence() throws Exception {
    var migration =
        Files.readString(
            Path.of("src/main/resources/db/changelog/changes/048-pollen-reservation-decimal.sql"));
    assertThat(migration)
        .contains(
            "jsonb_typeof(value) = 'number'",
            "::numeric > 0",
            "trunc(",
            "drop constraint pollen_amendment_evidence",
            "pollen_reservation_amount_evidence",
            "payload->'amount'",
            "payload#>'{amendment,previousGrams}'",
            "receipt->'requestedAmount'",
            "receipt->'confirmedAmount'");
    assertThat(migration.toLowerCase())
        .doesNotContain(
            "::integer",
            "disable trigger",
            "drop trigger",
            "update pollen_operations",
            "grant ",
            "revoke ");
    assertThat(
            Files.readString(Path.of("src/main/resources/db/changelog/db.changelog-master.yaml")))
        .contains("db/changelog/changes/048-pollen-reservation-decimal.sql");
  }

  @Test
  void proposedProviderSchemaAcceptsExactDecimalsAndLegacyWholeGramNumbers() throws Exception {
    var schema =
        new ObjectMapper()
            .readTree(
                Files.readString(
                    Path.of("src/main/resources/openapi/pollen-tree-v1-proposed.json")))
            .path("components")
            .path("schemas");
    for (String name : new String[] {"Reservation", "Request", "Confirm"}) {
      var properties = schema.path(name).path("properties");
      for (String field : new String[] {"requestedAmount", "confirmedAmount"}) {
        if (!properties.has(field)) {
          continue;
        }
        assertThat(properties.path(field).path("type").asText()).isEqualTo("number");
        assertThat(properties.path(field).path("minimum").decimalValue())
            .isEqualByComparingTo("0.001");
        assertThat(properties.path(field).path("multipleOf").decimalValue())
            .isEqualByComparingTo("0.001");
      }
    }
  }
}
