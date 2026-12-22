package com.seasonplan.monitoring.adapter.out.http;

import com.seasonplan.monitoring.application.port.MetricSourceClient;
import com.seasonplan.shared.http.TrustedJsonClient;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** PROPOSED metrics-v1; no caller-selected URL or authority claims. */
public final class RestMetricSourceClient implements MetricSourceClient {
  private final TrustedJsonClient http;

  /** Creates a REST metric source client with the supplied HTTP. */
  public RestMetricSourceClient(TrustedJsonClient http) {
    this.http = http;
  }

  /** Fetches the metric source. */
  public Page fetch(UUID plan, String source, String cursor, int limit) {
    if (limit < 1 || limit > 500 || cursor == null || cursor.length() > 512) {
      throw new IllegalArgumentException("invalid source bounds");
    }
    var page =
        http.get(
            "/api/v1/observations?seasonPlanId="
                + plan
                + "&source="
                + URLEncoder.encode(source, StandardCharsets.UTF_8)
                + "&cursor="
                + URLEncoder.encode(cursor, StandardCharsets.UTF_8)
                + "&limit="
                + limit,
            Page.class);
    if (!plan.equals(page.seasonPlanId())
        || !source.equals(page.source())
        || page.observations().size() > limit
        || page.observations().stream()
            .anyMatch(
                o ->
                    !source.equals(o.source())
                        || !page.sourceVersion().equals(o.sourceVersion()))) {
      throw new IllegalArgumentException("wrong metric source scope");
    }
    return page;
  }
}
