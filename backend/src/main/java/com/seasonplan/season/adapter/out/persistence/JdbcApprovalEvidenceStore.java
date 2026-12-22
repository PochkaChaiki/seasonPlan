package com.seasonplan.season.adapter.out.persistence;

import com.seasonplan.season.api.SeasonApprovalEvidence.CalendarRenewal;
import com.seasonplan.season.api.SeasonApprovalEvidence.ConditionReceipt;
import com.seasonplan.season.api.SeasonApprovalEvidence.LaunchSanction;
import com.seasonplan.season.application.port.ApprovalEvidenceStore;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** PostgreSQL implementation of the approval evidence store contract. */
@Repository
public class JdbcApprovalEvidenceStore implements ApprovalEvidenceStore {
  private static final String SANCTIONS =
      """
      select s.id, s.approval_id, s.actor_id, s.recorded_at, a.season_plan_id, a.material_revision
        from season_launch_sanctions s join season_planning_acceptance a on a.edit_version = s.approval_id
      """;
  private final JdbcTemplate jdbc;

  /** Creates a JDBC approval evidence store with the supplied JDBC. */
  public JdbcApprovalEvidenceStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public List<ConditionReceipt> conditions(UUID approval) {
    return List.copyOf(
        jdbc.query(
            "select * from season_condition_evidence where approval_id=? order by condition_key",
            (rs, row) ->
                new ConditionReceipt(
                    approval,
                    rs.getString("condition_key"),
                    rs.getString("evidence_reference"),
                    rs.getString("policy_version"),
                    rs.getObject("actor_id", UUID.class),
                    rs.getTimestamp("recorded_at").toInstant()),
            approval));
  }

  @Override
  public void append(ConditionReceipt receipt) {
    jdbc.update(
        """
        insert into season_condition_evidence(approval_id,condition_key,evidence_reference,policy_version,actor_id,recorded_at)
        values (?,?,?,?,?,?)
        """,
        receipt.approvalId(),
        receipt.conditionKey(),
        receipt.evidenceReference(),
        receipt.policyVersion(),
        receipt.actorId(),
        Timestamp.from(receipt.recordedAt()));
  }

  @Override
  public void append(CalendarRenewal renewal) {
    jdbc.update(
        """
        insert into season_calendar_renewals(approval_id,previous_receipt_id,receipt_id,policy_version,actor_id,recorded_at)
        values (?,?,?,?,?,?)
        """,
        renewal.approvalId(),
        renewal.previousReceiptId(),
        renewal.receiptId(),
        renewal.policyVersion(),
        renewal.actorId(),
        Timestamp.from(renewal.recordedAt()));
  }

  @Override
  public void append(LaunchSanction sanction) {
    jdbc.update(
        "insert into season_launch_sanctions(id,approval_id,actor_id,recorded_at) values (?,?,?,?)",
        sanction.id(),
        sanction.approvalId(),
        sanction.actorId(),
        Timestamp.from(sanction.recordedAt()));
  }

  @Override
  public Optional<CalendarRenewal> latestCalendar(UUID approval) {
    return jdbc
        .query(
            """
            select c.* from season_calendar_renewals c where c.approval_id = ? and not exists
                (select 1 from season_calendar_renewals next where next.previous_receipt_id = c.receipt_id)
            """,
            (rs, row) ->
                new CalendarRenewal(
                    approval,
                    rs.getObject("previous_receipt_id", UUID.class),
                    rs.getObject("receipt_id", UUID.class),
                    rs.getString("policy_version"),
                    rs.getObject("actor_id", UUID.class),
                    rs.getTimestamp("recorded_at").toInstant()),
            approval)
        .stream()
        .findFirst();
  }

  @Override
  public Optional<LaunchSanction> sanction(UUID id) {
    return jdbc
        .query(SANCTIONS + " where s.id = ?", JdbcApprovalEvidenceStore::readSanction, id)
        .stream()
        .findFirst();
  }

  @Override
  public Optional<LaunchSanction> latestSanction(UUID approval) {
    return jdbc
        .query(
            SANCTIONS + " where s.approval_id = ? order by s.decision_order desc limit 1",
            JdbcApprovalEvidenceStore::readSanction,
            approval)
        .stream()
        .findFirst();
  }

  private static LaunchSanction readSanction(ResultSet rs, int row) throws SQLException {
    return new LaunchSanction(
        rs.getObject("id", UUID.class),
        rs.getObject("season_plan_id", UUID.class),
        rs.getObject("approval_id", UUID.class),
        rs.getLong("material_revision"),
        rs.getObject("actor_id", UUID.class),
        rs.getTimestamp("recorded_at").toInstant());
  }
}
