package com.seasonplan.season.adapter.out.persistence;

import com.seasonplan.season.api.CommandTransaction;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Serializes aggregate commands by plan; external mutations must occur before entering this
 * transaction.
 */
public final class JdbcCommandTransaction implements CommandTransaction {
  private final JdbcTemplate jdbc;
  private final TransactionTemplate transaction;

  /** Creates a JDBC command transaction from the supplied JDBC and manager. */
  public JdbcCommandTransaction(JdbcTemplate jdbc, PlatformTransactionManager manager) {
    this.jdbc = jdbc;
    this.transaction = new TransactionTemplate(manager);
  }

  @Override
  public <T> T create(Supplier<T> command) {
    return transaction.execute(status -> command.get());
  }

  @Override
  public <T> T execute(UUID seasonPlanId, Supplier<T> command) {
    return transaction.execute(
        status -> {
          try {
            jdbc.queryForObject(
                "select id from season_plans where id = ? and deleted_at is null for update",
                UUID.class,
                seasonPlanId);
          } catch (org.springframework.dao.EmptyResultDataAccessException missing) {
            throw new com.seasonplan.shared.application.NotFoundException(
                "season plan not found: " + seasonPlanId);
          }
          return command.get();
        });
  }
}
