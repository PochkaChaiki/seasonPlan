package com.seasonplan.lifecycle.infrastructure.jdbc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.seasonplan.audit.adapter.out.persistence.InMemoryAuditLogRepository;
import com.seasonplan.audit.adapter.out.persistence.JdbcAuditLogRepository;
import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditLogEntry;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class AuditAppendIdempotencyTest {
  private final AuditLogEntry original =
      new AuditLogEntry(
          UUID.randomUUID(),
          UUID.randomUUID(),
          AuditAction.POLLEN_RESERVATION_CONFIRMED,
          "guardian",
          Instant.parse("2026-01-01T00:00:00Z"),
          "ok");
  private final AuditLogEntry retry =
      new AuditLogEntry(
          original.id(),
          original.seasonPlanId(),
          original.action(),
          original.actorId(),
          original.createdAt().plusSeconds(10),
          original.comment());

  @Test
  void inMemoryReplayPreservesOriginalTimestampAndRejectsChangedEvent() {
    var repository = new InMemoryAuditLogRepository();
    repository.append(original);
    assertThat(repository.append(retry)).isEqualTo(original);
    assertThat(repository.entriesFor(original.seasonPlanId())).containsExactly(original);
    assertThatThrownBy(() -> repository.append(changed()))
        .isInstanceOf(IllegalStateException.class);
    assertThat(repository.entriesFor(original.seasonPlanId())).containsExactly(original);
  }

  @Test
  void jdbcReplayUsesInsertOnlyConflictHandlingAndReturnsOriginalEvent() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    doReturn(List.of(original))
        .when(jdbc)
        .query(
            anyString(),
            org.mockito.ArgumentMatchers.<RowMapper<AuditLogEntry>>any(),
            eq(original.id()));
    var repository = new JdbcAuditLogRepository(jdbc);
    assertThat(repository.append(retry)).isEqualTo(original);
    verify(jdbc)
        .update(
            contains("on conflict (id) do nothing"),
            eq(retry.id()),
            eq(retry.seasonPlanId()),
            eq(retry.action().name()),
            eq(retry.actorId()),
            any(java.sql.Timestamp.class),
            eq(retry.comment()),
            eq(retry.objectId()));
    assertThatThrownBy(() -> repository.append(changed()))
        .isInstanceOf(IllegalStateException.class);
  }

  private AuditLogEntry changed() {
    return new AuditLogEntry(
        original.id(),
        original.seasonPlanId(),
        original.action(),
        "another-actor",
        original.createdAt(),
        "changed");
  }
}
