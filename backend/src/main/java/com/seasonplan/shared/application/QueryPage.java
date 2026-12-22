package com.seasonplan.shared.application;

import com.seasonplan.shared.domain.DomainValidationException;
import java.util.List;
import java.util.Map;

/** A bounded page of query results and its pagination metadata. */
public record QueryPage<T>(List<T> items, boolean hasMore) {
  /** Creates a query page from the supplied items and has more. */
  public QueryPage {
    items = List.copyOf(items);
  }

  /** Inputs for query page. */
  public record Request(int limit, int offset) {
    /** Creates a request from the supplied limit and offset. */
    public Request {
      if (limit < 1 || limit > 100 || offset < 0 || offset > 100_000) {
        throw invalid("page", "limit must be 1..100 and offset must be 0..100000");
      }
    }
  }

  /** Checks the text. */
  public static void checkText(String field, String value, int maxLength) {
    if (value != null
        && (value.isBlank() || value.length() > maxLength || value.indexOf('\0') >= 0)) {
      throw invalid(field, "invalid query text");
    }
  }

  /** Returns the invalid. */
  public static DomainValidationException invalid(String field, String message) {
    return new DomainValidationException(Map.of(field, List.of(message)));
  }
}
