package com.seasonplan.shared.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLParameters;

/** Trusted server configuration only. No redirects, bounded bytes and whole-response deadline. */
public final class TrustedJsonClient {
  private final URI base;
  private final String key;
  private final Duration timeout;
  private final int maxBytes;
  private final ObjectMapper json;
  private final HttpClient http;

  /** Creates a trusted JSON client with its required collaborators. */
  public TrustedJsonClient(
      URI base, String key, Duration timeout, int maxBytes, ObjectMapper json) {
    this(base, key, timeout, maxBytes, json, false);
  }

  private TrustedJsonClient(
      URI base, String key, Duration timeout, int maxBytes, ObjectMapper json, boolean localTest) {
    if (base == null
        || base.getHost() == null
        || base.getUserInfo() != null
        || base.getQuery() != null
        || base.getFragment() != null
        || !("https".equals(base.getScheme())
            || localTest
                && "http".equals(base.getScheme())
                && List.of("localhost", "127.0.0.1", "[::1]").contains(base.getHost()))
        || !List.of("", "/").contains(base.getPath())) {
      throw new IllegalArgumentException("trusted HTTPS origin required");
    }
    if (key == null
        || key.isBlank()
        || key.contains("\r")
        || key.contains("\n")
        || timeout == null
        || timeout.toMillis() < 1
        || timeout.toSeconds() > 30
        || maxBytes < 1
        || maxBytes > 2_000_000) {
      throw new IllegalArgumentException("invalid transport bounds");
    }
    this.base = base;
    this.key = key;
    this.timeout = timeout;
    this.maxBytes = maxBytes;
    this.json =
        json.copy()
            .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    var ssl = new SSLParameters();
    ssl.setProtocols(new String[] {"TLSv1.3", "TLSv1.2"});
    this.http =
        HttpClient.newBuilder()
            .connectTimeout(timeout)
            .followRedirects(HttpClient.Redirect.NEVER)
            .sslParameters(ssl)
            .build();
  }

  /** Explicit loopback-only stub test adapter; never used by runtime configuration. */
  public static TrustedJsonClient forLocalTest(
      URI base, String key, Duration timeout, int maxBytes, ObjectMapper json) {
    return new TrustedJsonClient(base, key, timeout, maxBytes, json, true);
  }

  /** Returns the post. */
  public <T> T post(String path, Object body, Class<T> type) {
    return exchange(path, body, type);
  }

  /** Returns the trusted JSON matching the supplied criteria. */
  public <T> T get(String path, Class<T> type) {
    return exchange(path, null, type);
  }

  private <T> T exchange(String path, Object body, Class<T> type) {
    if (!path.startsWith("/api/v1/") || path.startsWith("//") || path.contains("#")) {
      throw new IllegalArgumentException("invalid provider path");
    }
    CompletableFuture<HttpResponse<byte[]>> pending = null;
    try {
      var request =
          HttpRequest.newBuilder(base.resolve(path))
              .timeout(timeout)
              .header("X-API-Key", key)
              .header("Accept", "application/json");
      if (body != null) {
        request
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
      } else {
        request.GET();
      }
      pending = http.sendAsync(request.build(), info -> limited());
      var response = pending.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
      if (response.statusCode() != 200) {
        throw new IllegalStateException("provider denied or unavailable");
      }
      return json.readValue(response.body(), type);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("provider interrupted");
    } catch (Exception ex) {
      if (pending != null) {
        pending.cancel(true);
      }
      throw new IllegalStateException("provider response unavailable or invalid");
    }
  }

  private HttpResponse.BodySubscriber<byte[]> limited() {
    var delegate = HttpResponse.BodySubscribers.ofByteArray();
    return new HttpResponse.BodySubscriber<>() {
      private Flow.Subscription subscription;
      private long size;

      public CompletionStage<byte[]> getBody() {
        return delegate.getBody();
      }

      public void onSubscribe(Flow.Subscription value) {
        subscription = value;
        delegate.onSubscribe(value);
      }

      public void onNext(List<ByteBuffer> buffers) {
        for (var buffer : buffers) {
          size += buffer.remaining();
        }
        if (size > maxBytes) {
          subscription.cancel();
          delegate.onError(new IllegalStateException("provider body limit"));
        } else {
          delegate.onNext(buffers);
        }
      }

      public void onError(Throwable error) {
        delegate.onError(error);
      }

      public void onComplete() {
        delegate.onComplete();
      }
    };
  }
}
