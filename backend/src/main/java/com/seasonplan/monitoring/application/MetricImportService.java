package com.seasonplan.monitoring.application;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.monitoring.api.MetricIngestion;
import com.seasonplan.monitoring.application.port.MetricImportJobs;
import com.seasonplan.monitoring.application.port.MetricSourceClient;
import com.seasonplan.monitoring.application.port.MetricSourcePolicy;
import com.seasonplan.season.api.CommandTransaction;
import java.time.Clock;

/**
 * Remote read is outside the season transaction; import, audit and cursor advance commit together.
 */
public final class MetricImportService {
  private final MetricImportJobs jobs;
  private final MetricSourceClient source;
  private final MetricIngestion ingestion;
  private final CommandTransaction tx;
  private final AuditTrail audit;
  private final MetricSourcePolicy policy;
  private final Clock clock;

  /** Creates a metric import service with its required collaborators. */
  public MetricImportService(
      MetricImportJobs jobs,
      MetricSourceClient source,
      MetricIngestion ingestion,
      CommandTransaction tx,
      AuditTrail audit,
      MetricSourcePolicy policy,
      Clock clock) {
    this.jobs = jobs;
    this.source = source;
    this.ingestion = ingestion;
    this.tx = tx;
    this.audit = audit;
    this.policy = policy;
    this.clock = clock;
  }

  /** Processes one eligible metric import item, if available. */
  public boolean runOne() {
    var claimed = jobs.claim(clock.instant());
    if (claimed.isEmpty()) {
      return false;
    }
    var job = claimed.get();
    try {
      String version = policy.version();
      if (version == null || version.isBlank()) {
        throw new IllegalStateException("source policy unavailable");
      }
      var actor = policy.authorize(job.planId(), job.source());
      var page = source.fetch(job.planId(), job.source(), job.cursor(), job.batchLimit());
      tx.execute(
          job.planId(),
          () -> {
            jobs.requireClaim(job, clock.instant());
            if (!page.observations().isEmpty()) {
              ingestion.importMetrics(
                  job.planId(), new MetricIngestion.Batch(page.observations()), actor);
            }
            audit.appendForObject(
                job.planId(),
                job.id().toString(),
                AuditAction.METRIC_SOURCE_IMPORTED,
                actor.userId().toString(),
                "source="
                    + job.source()
                    + " job="
                    + job.id()
                    + " claim="
                    + job.token()
                    + " sourceVersion="
                    + page.sourceVersion()
                    + " count="
                    + page.observations().size()
                    + " policy="
                    + version);
            jobs.complete(job, page.nextCursor(), version, clock.instant());
            return null;
          });
    } catch (RuntimeException ex) {
      jobs.fail(job, clock.instant(), "SOURCE_IMPORT_UNAVAILABLE");
    }
    return true;
  }
}
