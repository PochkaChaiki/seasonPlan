package com.seasonplan.pollen.adapter.out.http;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.pollen.api.PollenTreeUnavailableException;
import com.seasonplan.pollen.application.port.PollenProviderRejectedException;
import com.seasonplan.pollen.application.port.PollenTreeClient;
import com.seasonplan.pollen.domain.PollenCapacity;
import com.seasonplan.pollen.domain.PollenReservation;
import com.seasonplan.pollen.domain.PollenReservationStatus;
import com.seasonplan.shared.application.NotFoundException;
import com.seasonplan.shared.domain.DomainValidationException;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Proposed Tree JSON contract, not a verified provider API. No local authority, fallback or command
 * retries.
 */
public final class RestPollenTreeClient implements PollenTreeClient {
  private static final int MAX_DENIAL_BYTES = 4096;
  private static final com.fasterxml.jackson.databind.ObjectReader CAPACITY_DENIAL_READER =
      new ObjectMapper()
          .readerFor(CapacityDenial.class)
          .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  private final RestClient client;

  /** Creates a REST Pollen Tree client with the supplied client. */
  public RestPollenTreeClient(RestClient client) {
    this.client = Objects.requireNonNull(client);
  }

  @Override
  public PollenCapacity capacity() {
    CapacityResponse response =
        exchange(HttpMethod.GET, "/capacity", null, CapacityResponse.class, false, null);
    require(
        response != null
            && response.availableGrams() != null
            && response.availableGrams().signum() >= 0
            && nonblank(response.version()));
    return new PollenCapacity(response.availableGrams(), response.version());
  }

  @Override
  public Optional<PollenReservation> findById(UUID reservationId) {
    ReservationResponse response =
        exchange(
            HttpMethod.GET,
            "/reservations/" + reservationId,
            null,
            ReservationResponse.class,
            true,
            null);
    if (response == null) {
      return Optional.empty();
    }
    PollenReservation result = reservation(response);
    require(result.id().equals(reservationId));
    return Optional.of(result);
  }

  @Override
  public Optional<PollenReservation> findLatestBySeasonPlanId(UUID seasonPlanId) {
    ReservationResponse response =
        exchange(
            HttpMethod.GET,
            "/season-plans/" + seasonPlanId + "/reservations/latest",
            null,
            ReservationResponse.class,
            true,
            null);
    if (response == null) {
      return Optional.empty();
    }
    PollenReservation result = reservation(response);
    require(result.seasonPlanId().equals(seasonPlanId));
    return Optional.of(result);
  }

  @Override
  public Optional<PollenReservation> findAuthoritativeConfirmedBySeasonPlanId(UUID seasonPlanId) {
    // Proposed provider contract: 200 with authoritativeKnown=true and nullable reservation; 404 is
    // unavailable.
    AuthorityResponse response =
        exchange(
            HttpMethod.GET,
            "/season-plans/" + seasonPlanId + "/reservations/authoritative",
            null,
            AuthorityResponse.class,
            false,
            null);
    require(response != null && Boolean.TRUE.equals(response.authoritativeKnown()));
    if (response.reservation() == null) {
      return Optional.empty();
    }
    PollenReservation result = reservation(response.reservation());
    require(
        result.seasonPlanId().equals(seasonPlanId)
            && result.status() == PollenReservationStatus.CONFIRMED);
    return Optional.of(result);
  }

  @Override
  public PollenReservation requestReservation(
      UUID seasonPlanId, UUID requestId, int requestedAmount, String actorId) {
    return requestReservation(
        seasonPlanId, requestId, BigDecimal.valueOf(requestedAmount), actorId);
  }

  @Override
  public PollenReservation requestReservation(
      UUID seasonPlanId, UUID requestId, BigDecimal requestedAmount, String actorId) {
    requestedAmount =
        com.seasonplan.pollen.domain.PollenConsumptionPolicy.reservationGrams(
            requestedAmount, "requestedAmount");
    ReservationResponse response =
        exchange(
            HttpMethod.POST,
            "/reservations",
            new ReservationRequest(seasonPlanId, requestId, requestedAmount, actorId),
            ReservationResponse.class,
            false,
            "requestedAmount");
    PollenReservation result = reservation(response);
    require(
        result.seasonPlanId().equals(seasonPlanId)
            && requestId.equals(response.requestId())
            && result.requestedAmount().compareTo(requestedAmount) == 0);
    // A stable request retry may return the reservation's now-terminal state.
    return result;
  }

  @Override
  public PollenReservation confirmReservation(
      UUID reservationId, int confirmedAmount, String comment, String actorId) {
    return confirmReservation(reservationId, BigDecimal.valueOf(confirmedAmount), comment, actorId);
  }

  @Override
  public PollenReservation confirmReservation(
      UUID reservationId, BigDecimal confirmedAmount, String comment, String actorId) {
    confirmedAmount =
        com.seasonplan.pollen.domain.PollenConsumptionPolicy.reservationGrams(
            confirmedAmount, "confirmedAmount");
    PollenReservation before =
        decisionSource(
            reservationId, PollenReservationStatus.CONFIRMED, confirmedAmount, comment, actorId);
    if (!before.requiresDecision(
        PollenReservationStatus.CONFIRMED, confirmedAmount, comment, actorId)) {
      return before;
    }

    ReservationResponse response =
        exchange(
            HttpMethod.POST,
            "/reservations/" + reservationId + "/confirm",
            new ConfirmationRequest(confirmedAmount, comment, actorId),
            ReservationResponse.class,
            false,
            "confirmedAmount");
    PollenReservation result =
        decision(response, before, PollenReservationStatus.CONFIRMED, comment, actorId);
    require(result.confirmedAmount().compareTo(confirmedAmount) == 0);
    return result;
  }

  @Override
  public PollenReservation rejectReservation(UUID reservationId, String comment, String actorId) {
    PollenReservation before =
        decisionSource(reservationId, PollenReservationStatus.REJECTED, null, comment, actorId);
    if (!before.requiresDecision(PollenReservationStatus.REJECTED, null, comment, actorId)) {
      return before;
    }

    ReservationResponse response =
        exchange(
            HttpMethod.POST,
            "/reservations/" + reservationId + "/reject",
            new RejectionRequest(comment, actorId),
            ReservationResponse.class,
            false,
            "comment");
    return decision(response, before, PollenReservationStatus.REJECTED, comment, actorId);
  }

  @Override
  public Optional<Summary> summary(UUID planId) {
    UsageResponse response =
        exchange(
            HttpMethod.GET,
            "/season-plans/" + planId + "/usage",
            null,
            UsageResponse.class,
            true,
            null);
    return response == null ? Optional.empty() : Optional.of(summary(response, planId));
  }

  private Summary summary(UsageResponse response, UUID planId) {
    require(
        response != null
            && planId.equals(response.seasonPlanId())
            && response.reservationId() != null
            && response.confirmedGrams() != null
            && response.actualGrams() != null
            && nonblank(response.version()));
    try {
      return new Summary(
          response.reservationId(),
          response.confirmedGrams(),
          response.actualGrams(),
          response.version());
    } catch (IllegalArgumentException error) {
      throw unavailable();
    }
  }

  @Override
  public Summary recordConsumption(UUID planId, UUID clientEventId, BigDecimal grams) {
    BigDecimal normalized = Objects.requireNonNull(grams).setScale(3, RoundingMode.HALF_UP);
    if (normalized.signum() <= 0) {
      throw new IllegalArgumentException("consumption grams must be positive");
    }
    UsageResponse response =
        exchange(
            HttpMethod.POST,
            "/season-plans/" + planId + "/consumptions",
            new ConsumptionRequest(clientEventId, normalized),
            UsageResponse.class,
            false,
            "grams");
    Summary result = summary(response, planId);
    require(
        clientEventId.equals(response.clientEventId())
            && result.actualGrams().compareTo(normalized) >= 0);
    // The provider must return the original event snapshot on retry, not its current aggregate.
    return result;
  }

  private PollenReservation decisionSource(
      UUID id,
      PollenReservationStatus status,
      BigDecimal confirmedAmount,
      String comment,
      String actorId) {
    PollenReservation result =
        findById(id).orElseThrow(() -> new NotFoundException("pollen reservation not found"));
    try {
      result.requiresDecision(status, confirmedAmount, comment, actorId);
    } catch (com.seasonplan.shared.domain.DomainValidationException denial) {
      throw new PollenProviderRejectedException(denial.fieldErrors());
    }
    return result;
  }

  private PollenReservation decision(
      ReservationResponse response,
      PollenReservation before,
      PollenReservationStatus status,
      String comment,
      String actorId) {
    PollenReservation result = reservation(response);
    require(
        result.id().equals(before.id())
            && result.seasonPlanId().equals(before.seasonPlanId())
            && result.requestedAmount().equals(before.requestedAmount())
            && result.status() == status
            && Objects.equals(result.comment(), comment)
            && Objects.equals(result.confirmedBy(), actorId));
    return result;
  }

  private PollenReservation reservation(ReservationResponse response) {
    require(
        response != null
            && response.id() != null
            && response.seasonPlanId() != null
            && response.status() != null);
    PollenReservation result =
        new PollenReservation(
            response.id(), response.seasonPlanId(), exactGrams(response.requestedAmount()));
    switch (response.status()) {
      case "DRAFT", "PENDING" ->
          require(
              response.confirmedAmount() == null
                  && response.comment() == null
                  && response.confirmedBy() == null);
      case "CONFIRMED" -> {
        require(nonblank(response.confirmedBy()));
        result.confirm(
            exactGrams(response.confirmedAmount()), response.comment(), response.confirmedBy());
      }
      case "REJECTED" -> {
        require(
            response.confirmedAmount() == null
                && nonblank(response.comment())
                && nonblank(response.confirmedBy()));
        result.reject(response.comment(), response.confirmedBy());
      }
      default -> throw unavailable();
    }
    return result;
  }

  private BigDecimal exactGrams(BigDecimal amount) {
    require(amount != null && amount.signum() > 0);
    try {
      return com.seasonplan.pollen.domain.PollenConsumptionPolicy.reservationGrams(
          amount, "amount");
    } catch (DomainValidationException error) {
      throw unavailable();
    }
  }

  private <T> T exchange(
      HttpMethod method,
      String path,
      Object body,
      Class<T> type,
      boolean lookup,
      String denialField) {
    try {
      RestClient.RequestBodySpec request =
          client.method(method).uri(path).accept(MediaType.APPLICATION_JSON);
      if (body != null) {
        request.contentType(MediaType.APPLICATION_JSON).body(body);
      }
      return request.exchange(
          (outbound, response) -> {
            int status = response.getStatusCode().value();
            if (status == 404 && lookup) {
              return null;
            }
            // A mutation 404 reports neither authoritative rejection nor absence.
            if (denialField != null && (status == 400 || status == 409 || status == 422)) {
              if ((status == 409 || status == 422)
                  && List.of("requestedAmount", "confirmedAmount").contains(denialField)
                  && isCapacityDenial(response)) {
                throw PollenProviderRejectedException.insufficientCapacity(denialField);
              }
              throw invalid(denialField, "Pollen Tree rejected the operation");
            }
            require(status == 200 || (method == HttpMethod.POST && status == 201));
            T result = response.bodyTo(type);
            require(result != null);
            return result;
          });
    } catch (RestClientException error) {
      // Do not retain response bodies or credential-bearing transport diagnostics.
      throw unavailable();
    }
  }

  private static boolean isCapacityDenial(
      RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response) {
    var type = response.getHeaders().getContentType();
    if (type == null || !MediaType.APPLICATION_JSON.isCompatibleWith(type)) {
      return false;
    }
    try {
      byte[] body = response.getBody().readNBytes(MAX_DENIAL_BYTES + 1);
      if (body.length > MAX_DENIAL_BYTES) {
        return false;
      }
      CapacityDenial denial = CAPACITY_DENIAL_READER.readValue(body);
      return denial != null
          && "pollen-tree-v1".equals(denial.contractVersion())
          && "INSUFFICIENT_CAPACITY".equals(denial.code());
    } catch (IOException malformedDenial) {
      return false;
    }
  }

  private static void require(boolean valid) {
    if (!valid) {
      throw unavailable();
    }
  }

  private static boolean nonblank(String value) {
    return value != null && !value.isBlank();
  }

  private static PollenTreeUnavailableException unavailable() {
    return new PollenTreeUnavailableException("Pollen Tree is unavailable");
  }

  private static DomainValidationException invalid(String field, String message) {
    return new PollenProviderRejectedException(Map.of(field, List.of(message)));
  }

  /** Returned data for authority. */
  public record AuthorityResponse(Boolean authoritativeKnown, ReservationResponse reservation) {}

  /** Inputs for reservation. */
  public record ReservationRequest(
      UUID seasonPlanId, UUID requestId, BigDecimal requestedAmount, String actorId) {}

  /** Inputs for confirmation. */
  public record ConfirmationRequest(BigDecimal confirmedAmount, String comment, String actorId) {}

  /** Inputs for rejection. */
  public record RejectionRequest(String comment, String actorId) {}

  /** Inputs for consumption. */
  public record ConsumptionRequest(UUID clientEventId, BigDecimal grams) {}

  private record CapacityDenial(String contractVersion, String code) {}

  /** Returned data for capacity. */
  public record CapacityResponse(BigDecimal availableGrams, String version) {}

  /** Returned data for reservation. */
  public record ReservationResponse(
      UUID id,
      UUID seasonPlanId,
      UUID requestId,
      BigDecimal requestedAmount,
      BigDecimal confirmedAmount,
      String status,
      String comment,
      String confirmedBy) {}

  /** Returned data for usage. */
  public record UsageResponse(
      UUID seasonPlanId,
      UUID reservationId,
      BigDecimal confirmedGrams,
      BigDecimal actualGrams,
      String version,
      UUID clientEventId) {}
}
