package com.seasonplan.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.reference.adapter.out.http.RestNaturalCalendarClient;
import com.seasonplan.reference.api.CalendarRequest;
import com.seasonplan.shared.http.TrustedJsonClient;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CalendarHttpClientTest {
  @Test
  void proposedCalendarMapsScopeAndRejectsUntrustedEvidence() throws Exception {
    var mapper = new ObjectMapper().findAndRegisterModules();
    var request = new CalendarRequest("SPRING", List.of("north"), List.of(), Map.of(), Map.of());
    var now = Instant.parse("2026-01-01T00:00:00Z");
    var body = new java.util.concurrent.atomic.AtomicReference<String>();
    var status = new java.util.concurrent.atomic.AtomicInteger(200);
    var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/api/v1/calendar/validations",
        e -> {
          assertThat(e.getRequestHeaders().getFirst("X-API-Key")).isEqualTo("test-key");
          assertThat(mapper.readTree(e.getRequestBody()).get("request").get("seasonType").asText())
              .isEqualTo("SPRING");
          byte[] bytes = body.get().getBytes(java.nio.charset.StandardCharsets.UTF_8);
          e.sendResponseHeaders(status.get(), bytes.length);
          e.getResponseBody().write(bytes);
          e.close();
        });
    server.start();
    try {
      URI uri = URI.create("http://localhost:" + server.getAddress().getPort());
      assertThatThrownBy(
              () -> new TrustedJsonClient(uri, "test-key", Duration.ofSeconds(1), 4096, mapper))
          .isInstanceOf(IllegalArgumentException.class);
      var transport =
          TrustedJsonClient.forLocalTest(uri, "test-key", Duration.ofSeconds(1), 4096, mapper);
      var client = new RestNaturalCalendarClient(transport, Clock.fixed(now, ZoneOffset.UTC));
      String valid =
          "{\"contractVersion\":\"calendar-v1-proposed\","
              + "\"ruleVersion\":\"r1\",\"snapshotId\":\"s1\",\"request\":"
              + mapper.writeValueAsString(request)
              + ",\"issuedAt\":\"2026-01-01T00:00:00Z\","
              + "\"validFrom\":\"2025-12-01T00:00:00Z\","
              + "\"validUntil\":\"2026-02-01T00:00:00Z\",\"findings\":[]}";
      body.set(valid);
      assertThat(client.evaluate(request).ruleVersion()).isEqualTo("r1");
      body.set(valid.replace("north", "south"));
      assertThatThrownBy(() -> client.evaluate(request)).isInstanceOf(RuntimeException.class);
      body.set(valid.replace("2026-02-01", "2025-12-31"));
      assertThatThrownBy(() -> client.evaluate(request)).isInstanceOf(RuntimeException.class);
      body.set("{}");
      assertThatThrownBy(() -> client.evaluate(request)).isInstanceOf(RuntimeException.class);
      body.set("x".repeat(5000));
      assertThatThrownBy(() -> client.evaluate(request)).isInstanceOf(RuntimeException.class);
      body.set(valid);
      status.set(403);
      assertThatThrownBy(() -> client.evaluate(request))
          .isInstanceOf(RuntimeException.class)
          .hasMessageNotContaining("test-key");
    } finally {
      server.stop(0);
    }
  }

  @Test
  void transportBoundsWholeBodyDeadlineAndDoesNotForwardRedirectCredentials() throws Exception {
    var redirects = new java.util.concurrent.atomic.AtomicInteger();
    var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
    server.createContext(
        "/api/v1/redirect",
        e -> {
          e.getResponseHeaders().add("Location", "/api/v1/trap");
          e.sendResponseHeaders(302, -1);
          e.close();
        });
    server.createContext(
        "/api/v1/trap",
        e -> {
          redirects.incrementAndGet();
          e.sendResponseHeaders(200, -1);
          e.close();
        });
    server.createContext(
        "/api/v1/slow",
        e -> {
          e.sendResponseHeaders(200, 10);
          try {
            Thread.sleep(1000);
            e.getResponseBody().write(new byte[10]);
          } catch (Exception ignored) {
            // The timeout can close the response before the write completes.
          } finally {
            e.close();
          }
        });
    server.start();
    try {
      var http =
          TrustedJsonClient.forLocalTest(
              URI.create("http://localhost:" + server.getAddress().getPort()),
              "secret",
              Duration.ofMillis(200),
              1024,
              new ObjectMapper());
      assertThatThrownBy(() -> http.get("/api/v1/redirect", Object.class))
          .isInstanceOf(IllegalStateException.class);
      assertThat(redirects).hasValue(0);
      assertThatThrownBy(() -> http.get("/api/v1/slow", Object.class))
          .isInstanceOf(IllegalStateException.class)
          .hasMessageNotContaining("secret");
    } finally {
      server.stop(0);
      ((java.util.concurrent.ExecutorService) server.getExecutor()).shutdownNow();
    }
  }
}
