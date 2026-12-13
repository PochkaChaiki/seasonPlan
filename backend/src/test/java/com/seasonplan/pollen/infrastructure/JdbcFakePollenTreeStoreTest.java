package com.seasonplan.pollen.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.pollen.adapter.out.fake.FakePollenTreeClient;
import com.seasonplan.pollen.adapter.out.fake.FakePollenTreeState;
import com.seasonplan.pollen.adapter.out.fake.PersistentFakePollenTreeClient;
import com.seasonplan.pollen.adapter.out.persistence.JdbcFakePollenTreeStore;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class JdbcFakePollenTreeStoreTest {
  private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
  private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
  private final ObjectMapper mapper = new ObjectMapper();
  private final SimpleTransactionStatus status = new SimpleTransactionStatus();
  private final JdbcFakePollenTreeStore store =
      new JdbcFakePollenTreeStore(jdbc, mapper, transactions);
  private String saved;

  @BeforeEach
  void setUp() throws Exception {
    saved =
        mapper.writeValueAsString(
            new FakePollenTreeClient(new BigDecimal("10.005")).snapshotState());
    when(transactions.getTransaction(any())).thenReturn(status);
    when(jdbc.queryForObject(anyString(), eq(String.class))).thenAnswer(invocation -> saved);
    when(jdbc.queryForObject(anyString(), eq(Boolean.class))).thenReturn(false);
    when(jdbc.update(anyString(), any(Object.class)))
        .thenAnswer(
            invocation -> {
              if (invocation.<String>getArgument(0).startsWith("update ")) {
                saved = invocation.getArgument(1);
              }
              return 1;
            });
  }

  @Test
  void readsDoNotWriteLockOrOpenAnIndependentTransaction() {
    var client = new PersistentFakePollenTreeClient(BigDecimal.TEN, store);
    clearInvocations(jdbc, transactions);
    UUID id = UUID.randomUUID();
    client.capacity();
    client.findById(id);
    client.findLatestBySeasonPlanId(id);
    client.findAuthoritativeConfirmedBySeasonPlanId(id);
    client.lookupRequest(id);
    client.summary(id);
    client.lookupConsumption(id, id);
    client.amendmentClient().orElseThrow().capabilities();
    client.amendmentClient().orElseThrow().lookup(id);
    verifyNoInteractions(transactions);
    verify(jdbc, never()).update(anyString(), any(Object.class));
    verify(jdbc, never())
        .queryForObject(org.mockito.ArgumentMatchers.contains("for update"), eq(String.class));
    verify(jdbc, org.mockito.Mockito.times(9))
        .queryForObject(
            "select state::text from public.educational_pollen_tree_state where id = 1",
            String.class);
  }

  @Test
  void readReusesTheCallerConnectionWithoutBorrowingAnotherConnection() throws Exception {
    final var dataSource = mock(DataSource.class);
    var connection = mock(Connection.class);
    var statement = mock(Statement.class);
    var rows = mock(ResultSet.class);
    var metadata = mock(ResultSetMetaData.class);
    when(connection.createStatement()).thenReturn(statement);
    when(statement.executeQuery(anyString())).thenReturn(rows);
    when(rows.next()).thenReturn(true, false);
    when(rows.getMetaData()).thenReturn(metadata);
    when(metadata.getColumnCount()).thenReturn(1);
    when(rows.getString(1)).thenReturn(saved);
    TransactionSynchronizationManager.bindResource(dataSource, new ConnectionHolder(connection));
    try {
      var callerStore =
          new JdbcFakePollenTreeStore(new JdbcTemplate(dataSource), mapper, transactions);
      assertThat(callerStore.read(FakePollenTreeClient::capacity).availableGrams())
          .isEqualByComparingTo("10.005");
      verifyNoInteractions(dataSource, transactions);
      verify(connection, never()).close();
      verify(statement)
          .executeQuery(
              "select state::text from public.educational_pollen_tree_state where id = 1");
    } finally {
      TransactionSynchronizationManager.unbindResource(dataSource);
    }
  }

  @Test
  void initializesBeforeTheFirstCommandJournalExistsAndDoesNotBlockTheJournaledRequest() {
    final var client = new PersistentFakePollenTreeClient(BigDecimal.TEN, store);
    verify(jdbc).update(org.mockito.ArgumentMatchers.startsWith("insert "), any(Object.class));
    var guard = ArgumentCaptor.forClass(String.class);
    verify(jdbc).queryForObject(guard.capture(), eq(Boolean.class));
    assertThat(guard.getValue())
        .contains(
            "public.pollen_reservation_bindings",
            "public.pollen_reservations",
            "public.pollen_operations where state <> 'DENIED'",
            "public.pollen_consumption_operations",
            "where state <> 'DENIED'");
    verify(transactions).commit(status);
    clearInvocations(jdbc, transactions);
    // The first request has now been journaled, before provider dispatch.
    when(jdbc.queryForObject(anyString(), eq(Boolean.class))).thenReturn(true);
    var reservation =
        client.requestReservation(UUID.randomUUID(), UUID.randomUUID(), 2, "guardian");
    assertThat(reservation.requestedAmount()).isEqualByComparingTo("2");
    verify(jdbc, never()).queryForObject(anyString(), eq(Boolean.class));
    verify(jdbc, never())
        .update(org.mockito.ArgumentMatchers.startsWith("insert "), any(Object.class));
    verify(transactions).commit(status);
  }

  @Test
  void emptyStoreFailsClosedOnIncompatibleApplicationHistory() {
    when(jdbc.queryForObject(anyString(), eq(Boolean.class))).thenReturn(true);
    assertThatThrownBy(() -> new PersistentFakePollenTreeClient(BigDecimal.TEN, store))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Cannot initialize educational Pollen Tree")
        .hasMessageContaining("operator")
        .hasMessageContaining("Do not delete application data");
    verify(transactions).rollback(status);
    verify(transactions, never()).commit(any());
  }

  @Test
  void existingProviderStateDoesNotRebuildOrRecheckApplicationHistory() {
    when(jdbc.update(anyString(), any(Object.class))).thenReturn(0);
    when(jdbc.queryForObject(anyString(), eq(Boolean.class))).thenReturn(true);
    var client = new PersistentFakePollenTreeClient(BigDecimal.ONE, store);
    assertThat(client.capacity().availableGrams()).isEqualByComparingTo("10.005");
    verify(jdbc, never()).queryForObject(anyString(), eq(Boolean.class));
  }

  @Test
  void locksAndCommitsOnlyIsolatedProviderStateInAnIndependentTransaction() throws Exception {
    UUID plan = UUID.randomUUID();
    final var result =
        store.transact(
            engine ->
                engine.requestReservation(
                    plan, UUID.randomUUID(), new BigDecimal("2.005"), "guardian"));
    var order = inOrder(transactions, jdbc);
    var definition = ArgumentCaptor.forClass(TransactionDefinition.class);
    order.verify(transactions).getTransaction(definition.capture());
    assertThat(definition.getValue().getPropagationBehavior())
        .isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    var select = ArgumentCaptor.forClass(String.class);
    order.verify(jdbc).queryForObject(select.capture(), eq(String.class));
    assertThat(select.getValue()).contains("public.educational_pollen_tree_state", "for update");
    var update = ArgumentCaptor.forClass(String.class);
    order.verify(jdbc).update(update.capture(), any(Object.class));
    assertThat(update.getValue()).contains("public.educational_pollen_tree_state");
    order.verify(transactions).commit(status);
    order.verifyNoMoreInteractions();
    var state = mapper.readValue(saved, FakePollenTreeState.class);
    assertThat(state.capacityGrams()).isEqualByComparingTo("10.005");
    assertThat(state.reservations().get(0).id()).isEqualTo(result.id());
    assertThat(
            new JdbcFakePollenTreeStore(jdbc, mapper, transactions)
                .read(engine -> engine.findById(result.id()))
                .orElseThrow()
                .requestedAmount())
        .isEqualByComparingTo("2.005");
  }

  @Test
  void rejectedOperationRollsBackWithoutSavingEngineState() {
    String before = saved;
    assertThatThrownBy(
            () ->
                store.transact(
                    engine -> {
                      engine.requestReservation(
                          UUID.randomUUID(), UUID.randomUUID(), 1, "guardian");
                      throw new IllegalStateException("abort");
                    }))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("abort");
    assertThat(saved).isEqualTo(before);
    verify(transactions).rollback(status);
    verify(transactions, never()).commit(any());
    verify(jdbc, never())
        .update(org.mockito.ArgumentMatchers.startsWith("update "), any(Object.class));
  }

  @Test
  void corruptProviderStateFailsClosedInsteadOfResettingCapacity() {
    saved = "{}";
    assertThatThrownBy(() -> store.transact(FakePollenTreeClient::capacity))
        .isInstanceOf(IllegalArgumentException.class);
    verify(transactions).rollback(status);
    verify(jdbc, never())
        .update(org.mockito.ArgumentMatchers.startsWith("update "), any(Object.class));
  }

  @Test
  void forwardMigrationIsIsolatedAndGrantsOnlyRequiredRuntimePrivileges() throws Exception {
    String migration =
        Files.readString(
            Path.of(
                "src/main/resources/db/changelog/changes/049-educational-pollen-tree-state.sql"));
    assertThat(migration)
        .contains(
            "create table educational_pollen_tree_state",
            "state jsonb not null",
            "revoke all on educational_pollen_tree_state from public, seasonplan_runtime",
            "grant select, insert, update on educational_pollen_tree_state to seasonplan_runtime");
    assertThat(migration.toLowerCase())
        .doesNotContain(
            "references ",
            "grant all",
            "grant delete",
            "pollen_operations",
            "pollen_reservations",
            "pollen_consumption_operations");
    String master =
        Files.readString(Path.of("src/main/resources/db/changelog/db.changelog-master.yaml"));
    assertThat(master.indexOf("049-educational-pollen-tree-state.sql"))
        .isGreaterThan(master.indexOf("048-pollen-reservation-decimal.sql"));
  }
}
