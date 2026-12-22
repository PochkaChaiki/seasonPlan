package com.seasonplan.identity.application.port;

import java.util.function.Supplier;

/** Capability boundary for account transaction. */
public interface AccountTransaction {
  /** Executes the supplied account transaction operation. */
  <T> T execute(Supplier<T> action);
}
