package com.seasonplan.pollen.adapter.out.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.pollen.adapter.out.fake.FakePollenTreeClient;
import com.seasonplan.pollen.adapter.out.fake.FakePollenTreeState;
import com.seasonplan.pollen.adapter.out.fake.FakePollenTreeStore;
import com.seasonplan.shared.adapter.out.persistence.JdbcJson;
import java.math.BigDecimal;
import java.util.function.Function;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Temporary educational provider storage, isolated from application journals and bindings. A single
 * row lock serializes provider mutations, including capacity checks, across instances. Reads use
 * the caller's JDBC connection and never rewrite the snapshot. Independent mutation transactions
 * keep accepted provider effects durable if application work rolls back.
 */
public final class JdbcFakePollenTreeStore implements FakePollenTreeStore {
  private final JdbcTemplate jdbc;
  private final ObjectMapper mapper;
  private final TransactionTemplate transaction;

  /** Uses an independent provider transaction, even if the caller has an active transaction. */
  public JdbcFakePollenTreeStore(
      JdbcTemplate jdbc, ObjectMapper mapper, PlatformTransactionManager transactions) {
    this.jdbc = jdbc;
    this.mapper = mapper;
    transaction = new TransactionTemplate(transactions);
    transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  @Override
  public void initialize(BigDecimal initialCapacity) {
    transaction.executeWithoutResult(
        status -> {
          int inserted =
              jdbc.update(
                  "insert into public.educational_pollen_tree_state (id, state)"
                      + " values (1, cast(? as jsonb)) on conflict (id) do nothing",
                  JdbcJson.write(
                      mapper, new FakePollenTreeClient(initialCapacity).snapshotState()));
          // Only a new store needs cutover checks. Startup precedes the first command journal.
          if (inserted == 1
              && !Boolean.FALSE.equals(
                  jdbc.queryForObject(
                      "select exists (select 1 from public.pollen_reservation_bindings)"
                          + " or exists (select 1 from public.pollen_reservations)"
                          + " or exists (select 1 from public.pollen_operations"
                          + " where state <> 'DENIED')"
                          + " or exists (select 1 from public.pollen_consumption_operations"
                          + " where state <> 'DENIED')",
                      Boolean.class))) {
            throw new IllegalStateException(
                "Cannot initialize educational Pollen Tree:"
                    + " incompatible application pollen history."
                    + " An operator must restore the matching provider state"
                    + " or use the original provider. Do not delete application data"
                    + " or rebuild provider state from local receipts.");
          }
        });
  }

  @Override
  public <T> T read(Function<FakePollenTreeClient, T> operation) {
    String json =
        jdbc.queryForObject(
            "select state::text from public.educational_pollen_tree_state where id = 1",
            String.class);
    return operation.apply(rehydrate(json));
  }

  @Override
  public <T> T transact(Function<FakePollenTreeClient, T> operation) {
    return transaction.execute(
        status -> {
          String json =
              jdbc.queryForObject(
                  "select state::text from public.educational_pollen_tree_state"
                      + " where id = 1 for update",
                  String.class);
          FakePollenTreeClient engine = rehydrate(json);
          T result = operation.apply(engine);
          jdbc.update(
              "update public.educational_pollen_tree_state"
                  + " set state = cast(? as jsonb) where id = 1",
              JdbcJson.write(mapper, engine.snapshotState()));
          return result;
        });
  }

  private FakePollenTreeClient rehydrate(String json) {
    try {
      return new FakePollenTreeClient(mapper.readValue(json, FakePollenTreeState.class));
    } catch (JsonProcessingException error) {
      throw new IllegalArgumentException(
          "Could not rehydrate educational Tree provider state", error);
    }
  }
}
