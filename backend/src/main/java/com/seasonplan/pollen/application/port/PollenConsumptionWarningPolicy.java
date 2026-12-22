package com.seasonplan.pollen.application.port;

import com.seasonplan.pollen.api.PollenPolicyUnavailableException;
import com.seasonplan.pollen.domain.PollenUsage;
import java.util.List;
import java.util.Set;

/**
 * Select before dispatch, evaluate the authoritative receipt under the same version on local
 * application.
 */
public interface PollenConsumptionWarningPolicy {
  /** Notification about pollen consumption warning policy. */
  record Notice(String key, Set<String> recipients, String message) {
    public Notice {
      if (key == null
          || !key.matches("[a-zA-Z0-9_-]{1,100}")
          || message == null
          || message.isBlank()) {
        throw new IllegalArgumentException("Valid consumption warning required");
      }
      recipients = Set.copyOf(recipients);
      if (recipients.isEmpty() || recipients.stream().anyMatch(String::isBlank)) {
        throw new IllegalArgumentException("Warning recipients required");
      }
    }
  }

  /** Returns the version identifier for pollen consumption warning. */
  String version();

  /** Returns the warnings. */
  List<Notice> warnings(String version, PollenUsage usage);

  /** Returns the version for legacy application. */
  default String versionForLegacyApplication() {
    throw new PollenPolicyUnavailableException("legacy-pollen-warning-application-v1");
  }
}
