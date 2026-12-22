package com.seasonplan.lifecycle.infrastructure.jdbc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seasonplan.season.adapter.out.persistence.JdbcCommandTransaction;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class JdbcCommandTransactionTest {
  @Test
  void locksPlanAndCommitsLocalWritesInOneTransaction() {
    var events = new ArrayList<String>();
    var jdbc = mock(JdbcTemplate.class);
    UUID id = UUID.randomUUID();
    when(jdbc.queryForObject(contains("for update"), eq(UUID.class), eq(id)))
        .thenAnswer(
            call -> {
              assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
              events.add("lock");
              return id;
            });
    var transaction = new JdbcCommandTransaction(jdbc, new RecordingManager(events));
    assertThat(
            transaction.execute(
                id,
                () -> {
                  events.add("writes");
                  return "result";
                }))
        .isEqualTo("result");
    assertThat(events).containsExactly("begin", "lock", "writes", "commit");
    assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
  }

  @Test
  void creationRunsAtomicallyWithoutLockingNonexistentPlan() {
    var events = new ArrayList<String>();
    var jdbc = mock(JdbcTemplate.class);
    var transaction = new JdbcCommandTransaction(jdbc, new RecordingManager(events));
    assertThat(
            transaction.create(
                () -> {
                  events.add("insert-and-audit");
                  return "created";
                }))
        .isEqualTo("created");
    assertThat(events).containsExactly("begin", "insert-and-audit", "commit");
    verifyNoInteractions(jdbc);
    events.clear();
    assertThatThrownBy(
            () ->
                transaction.create(
                    () -> {
                      events.add("insert");
                      throw new IllegalStateException("audit failed");
                    }))
        .hasMessage("audit failed");
    assertThat(events).containsExactly("begin", "insert", "rollback");
  }

  @Test
  void writeFailureRollsBackAndPropagatesWithoutCommitting() {
    var events = new ArrayList<String>();
    var jdbc = mock(JdbcTemplate.class);
    UUID id = UUID.randomUUID();
    when(jdbc.queryForObject(anyString(), eq(UUID.class), eq(id))).thenReturn(id);
    var transaction = new JdbcCommandTransaction(jdbc, new RecordingManager(events));
    var failure = new IllegalStateException("audit failed");
    assertThatThrownBy(
            () ->
                transaction.execute(
                    id,
                    () -> {
                      throw failure;
                    }))
        .isSameAs(failure);
    assertThat(events).containsExactly("begin", "rollback");
  }

  @Test
  void missingLockTargetIsNotFoundAndCommandIsNotInvoked() {
    var events = new ArrayList<String>();
    var jdbc = mock(JdbcTemplate.class);
    UUID id = UUID.randomUUID();
    when(jdbc.queryForObject(anyString(), eq(UUID.class), eq(id)))
        .thenThrow(new org.springframework.dao.EmptyResultDataAccessException(1));
    var transaction = new JdbcCommandTransaction(jdbc, new RecordingManager(events));
    assertThatThrownBy(
            () ->
                transaction.execute(
                    id,
                    () -> {
                      events.add("command");
                      return null;
                    }))
        .isInstanceOf(com.seasonplan.shared.application.NotFoundException.class);
    assertThat(events).containsExactly("begin", "rollback");
  }

  private static class RecordingManager extends AbstractPlatformTransactionManager {
    private final List<String> events;

    RecordingManager(List<String> events) {
      this.events = events;
    }

    @Override
    protected Object doGetTransaction() {
      return new Object();
    }

    @Override
    protected void doBegin(
        Object transaction, org.springframework.transaction.TransactionDefinition definition) {
      events.add("begin");
    }

    @Override
    protected void doCommit(DefaultTransactionStatus status) {
      events.add("commit");
    }

    @Override
    protected void doRollback(DefaultTransactionStatus status) {
      events.add("rollback");
    }
  }
}
