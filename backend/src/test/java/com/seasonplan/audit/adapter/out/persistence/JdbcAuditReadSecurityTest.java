package com.seasonplan.audit.adapter.out.persistence;

import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.seasonplan.audit.api.AuditQueries;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class JdbcAuditReadSecurityTest {
  @Test
  void plannerVisibilityAndFiltersPrecedePagination() {
    var jdbc = mock(JdbcTemplate.class);
    when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
    var actor = new CurrentActor(UUID.randomUUID(), "planner", Set.of(ActorRole.FAIRY_PLANNER));
    var plan = UUID.randomUUID();
    new JdbcAuditLogRepository(jdbc)
        .searchVisible(new AuditQueries.Filter(plan, null, "other", null, null, null, 2, 3), actor);
    verify(jdbc)
        .query(
            argThat(
                (String sql) ->
                    sql.contains("s.id = audit_log_entries.season_plan_id")
                        && sql.contains("s.created_by = ?")
                        && sql.contains("season_plan_id = ?")
                        && sql.indexOf("s.created_by = ?") < sql.indexOf("limit ?")),
            any(RowMapper.class),
            aryEq(new Object[] {actor.userId().toString(), plan, "other", 3, 3}));
  }
}
