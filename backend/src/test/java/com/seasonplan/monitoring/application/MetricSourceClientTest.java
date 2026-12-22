package com.seasonplan.monitoring.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.monitoring.adapter.out.http.RestMetricSourceClient;
import com.seasonplan.shared.http.TrustedJsonClient;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MetricSourceClientTest {
  @Test
  void boundedProposedSourceValidatesRoutingAndNeverFollowsRedirects() throws Exception {
    var body = new java.util.concurrent.atomic.AtomicReference<String>();
    var status = new java.util.concurrent.atomic.AtomicInteger(200);
    var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/api/v1/observations",
        e -> {
          assertThat(e.getRequestURI().getRawQuery()).contains("cursor=a%2Bb").contains("limit=5");
          byte[] bytes = body.get().getBytes();
          e.getResponseHeaders().add("Location", "http://localhost:1");
          e.sendResponseHeaders(status.get(), bytes.length);
          e.getResponseBody().write(bytes);
          e.close();
        });
    server.start();
    try {
      var json = new ObjectMapper().findAndRegisterModules();
      var http =
          TrustedJsonClient.forLocalTest(
              URI.create("http://localhost:" + server.getAddress().getPort()),
              "key",
              Duration.ofMillis(500),
              4096,
              json);
      var client = new RestMetricSourceClient(http);
      UUID plan = UUID.randomUUID();
      String valid =
          "{\"contractVersion\":\"metrics-v1-proposed\","
              + "\"source\":\"sensor\",\"sourceVersion\":\"v1\","
              + "\"seasonPlanId\":\""
              + plan
              + "\",\"nextCursor\":\"next\","
              + "\"observations\":[{\"territory\":\"north\",\"source\":\"sensor\","
              + "\"eventId\":\"event-1\",\"sourceVersion\":\"v1\","
              + "\"metric\":\"temperature\",\"unit\":\"CELSIUS\",\"value\":20,"
              + "\"observedAt\":\"2026-01-01T00:00:00Z\"}]}";
      body.set(valid);
      var page = client.fetch(plan, "sensor", "a+b", 5);
      assertThat(page.observations()).hasSize(1);
      assertThat(page.nextCursor()).isEqualTo("next");
      body.set(valid.replace("sensor", "other"));
      assertThatThrownBy(() -> client.fetch(plan, "sensor", "a+b", 5))
          .isInstanceOf(RuntimeException.class);
      body.set(valid.replace(plan.toString(), UUID.randomUUID().toString()));
      assertThatThrownBy(() -> client.fetch(plan, "sensor", "a+b", 5))
          .isInstanceOf(RuntimeException.class);
      body.set("{}");
      assertThatThrownBy(() -> client.fetch(plan, "sensor", "a+b", 5))
          .isInstanceOf(RuntimeException.class);
      body.set("x".repeat(5000));
      assertThatThrownBy(() -> client.fetch(plan, "sensor", "a+b", 5))
          .isInstanceOf(RuntimeException.class);
      body.set(valid);
      status.set(302);
      assertThatThrownBy(() -> client.fetch(plan, "sensor", "a+b", 5))
          .isInstanceOf(RuntimeException.class);
      status.set(401);
      assertThatThrownBy(() -> client.fetch(plan, "sensor", "a+b", 5))
          .isInstanceOf(RuntimeException.class);
    } finally {
      server.stop(0);
    }
  }
}
