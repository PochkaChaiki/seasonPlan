package com.seasonplan.reference;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProposedContractDocumentTest {
  @Test
  void proposedProviderContractsAreVersionedAndExplicitlyUnverified() throws Exception {
    var mapper = new ObjectMapper();
    for (String name : List.of("calendar", "metrics", "pollen-tree")) {
      var document =
          mapper.readTree(
              Files.readString(
                  Path.of("src/main/resources/openapi/" + name + "-v1-proposed.json")));
      assertThat(document.path("openapi").asText()).isEqualTo("3.0.3");
      assertThat(document.path("info").path("version").asText()).isEqualTo("1-proposed");
      assertThat(document.path("info").path("description").asText())
          .contains("PROPOSED")
          .contains("unverified");
      assertThat(document.path("paths").size()).isPositive();
      checkReferences(document, document);
    }
  }

  private void checkReferences(JsonNode root, JsonNode node) {
    if (node.isObject() && node.has("$ref")) {
      String reference = node.get("$ref").asText();
      assertThat(reference).startsWith("#/components/");
      assertThat(root.at(reference.substring(1)).isMissingNode()).isFalse();
    }
    node.elements().forEachRemaining(child -> checkReferences(root, child));
  }
}
