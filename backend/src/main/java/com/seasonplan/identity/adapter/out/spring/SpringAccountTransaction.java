package com.seasonplan.identity.adapter.out.spring;

import com.seasonplan.identity.application.port.AccountTransaction;
import java.util.function.Supplier;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Model for spring account transaction. */
public class SpringAccountTransaction implements AccountTransaction {
  private final TransactionTemplate transactions;

  /** Creates a spring account transaction with the supplied manager. */
  public SpringAccountTransaction(PlatformTransactionManager manager) {
    this.transactions = new TransactionTemplate(manager);
  }

  @Override
  public <T> T execute(Supplier<T> action) {
    return transactions.execute(status -> action.get());
  }
}
