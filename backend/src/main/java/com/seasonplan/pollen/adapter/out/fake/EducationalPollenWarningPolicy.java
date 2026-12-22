package com.seasonplan.pollen.adapter.out.fake;

import com.seasonplan.pollen.api.PollenPolicyUnavailableException;
import com.seasonplan.pollen.application.port.PollenConsumptionWarningPolicy;
import com.seasonplan.pollen.domain.PollenConsumptionPolicy;
import com.seasonplan.pollen.domain.PollenUsage;
import java.util.List;

/** Historical educational thresholds. Never selected in production by configuration defaults. */
public final class EducationalPollenWarningPolicy implements PollenConsumptionWarningPolicy {
  /** Returns the version identifier for pollen warning. */
  public String version() {
    return "educational-pollen-warning-v1";
  }

  /** Returns the version for legacy application. */
  public String versionForLegacyApplication() {
    return version();
  }

  /** Returns the warnings. */
  public List<Notice> warnings(String version, PollenUsage usage) {
    if (!version().equals(version)) {
      throw new PollenPolicyUnavailableException("pollen-consumption-warning-v1");
    }
    return PollenConsumptionPolicy.warnings(usage).stream()
        .map(
            w ->
                new Notice(
                    w.threshold(),
                    PollenConsumptionPolicy.recipients(w),
                    "Расход пыльцы: "
                        + usage.actualGrams()
                        + " / "
                        + usage.confirmedGrams()
                        + " g"))
        .toList();
  }
}
