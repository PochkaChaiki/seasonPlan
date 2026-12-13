package com.seasonplan.pollen.adapter.out.fake;

import java.math.BigDecimal;
import java.util.function.Function;

/** Simulator-only storage; application receipts must never become provider authority. */
public interface FakePollenTreeStore {
  /** Initializes before any application command can create a journal entry. */
  void initialize(BigDecimal initialCapacity);

  /** Reads a detached snapshot without writing, locking, or suspending the caller transaction. */
  <T> T read(Function<FakePollenTreeClient, T> operation);

  /** Serializes provider mutations and commits the snapshot independently of application work. */
  <T> T transact(Function<FakePollenTreeClient, T> operation);
}
