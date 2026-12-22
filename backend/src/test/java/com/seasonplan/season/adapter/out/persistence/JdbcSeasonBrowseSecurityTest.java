package com.seasonplan.season.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.api.SeasonBrowseQueries;
import com.seasonplan.shared.application.QueryPage;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class JdbcSeasonBrowseSecurityTest {
  @Test
  void filtersCreatorExactlyAndOrdersByCreationBeforePagination() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
    var queries = new JdbcSeasonBrowseQueries(jdbc, new ObjectMapper());
    queries.search(
        new SeasonBrowseQueries.Filter(null, " Forest ", " user ", null),
        new CurrentActor(UUID.randomUUID(), "chief", Set.of(ActorRole.CHIEF_GUARDIAN)),
        new QueryPage.Request(2, 1));
    verify(jdbc)
        .query(
            argThat(
                (String sql) ->
                    sql.contains("created_by = ?")
                        && !sql.contains("updated_by = ?")
                        && sql.contains("lower(trim(t.territory)) = lower(?)")
                        && sql.contains("order by created_at desc, id desc limit ? offset ?")),
            any(RowMapper.class),
            aryEq(new Object[] {"Forest", "user", 3, 1}));
  }

  @Test
  void plannerVisibilityAndLiteralSearchAreAppliedBeforeLimit() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
    var actor = new CurrentActor(UUID.randomUUID(), "planner", Set.of(ActorRole.FAIRY_PLANNER));
    var queries = new JdbcSeasonBrowseQueries(jdbc, new ObjectMapper());
    queries.search(
        new SeasonBrowseQueries.Filter(null, null, null, "a%_"),
        actor,
        new QueryPage.Request(1, 2));
    verify(jdbc)
        .query(
            argThat(
                (String sql) ->
                    sql.contains("created_by = ?")
                        && sql.contains("s.id::text")
                        && sql.contains("t.territory")
                        && sql.indexOf("created_by = ?") < sql.indexOf("limit ?")),
            any(RowMapper.class),
            aryEq(new Object[] {actor.userId().toString(), "%a!%!_%", "%a!%!_%", "%a!%!_%", 2, 2}));
  }

  @Test
  void unmatchedRoleCannotSearch() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    var queries = new JdbcSeasonBrowseQueries(jdbc, new ObjectMapper());
    var actor =
        new CurrentActor(UUID.randomUUID(), "participant", Set.of(ActorRole.FAIRY_PARTICIPANT));
    assertThatThrownBy(
            () ->
                queries.search(
                    new SeasonBrowseQueries.Filter(null, null, null, null),
                    actor,
                    new QueryPage.Request(1, 0)))
        .isInstanceOf(RuntimeException.class);
    verifyNoInteractions(jdbc);
  }

  @Test
  void multiRoleVisibilityIsBoundBeforePaginationAndStatusFilter() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
    var actor =
        new CurrentActor(
            UUID.randomUUID(), "user", Set.of(ActorRole.FAIRY_PLANNER, ActorRole.POLLEN_GUARDIAN));
    new JdbcSeasonBrowseQueries(jdbc, new ObjectMapper())
        .search(
            new SeasonBrowseQueries.Filter(
                com.seasonplan.season.domain.SeasonPlanStatus.DRAFT, null, null, null),
            actor,
            new QueryPage.Request(2, 0));
    verify(jdbc)
        .query(
            argThat(
                (String sql) ->
                    sql.contains("(created_by = ? or status in (?, ?, ?, ?, ?))")
                        && sql.contains("and status = ?")
                        && sql.indexOf("status in") < sql.indexOf("limit ?")),
            any(RowMapper.class),
            aryEq(
                new Object[] {
                  actor.userId().toString(),
                  "SUBMITTED",
                  "VERIFIED",
                  "APPROVED",
                  "RITUAL_READY",
                  "ACTIVE",
                  "DRAFT",
                  3,
                  0
                }));
  }

  @Test
  void operationalRoleCannotUseStatusFilterToSeeDrafts() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
    var actor = new CurrentActor(UUID.randomUUID(), "user", Set.of(ActorRole.CLIMATE_BALANCER));
    new JdbcSeasonBrowseQueries(jdbc, new ObjectMapper())
        .search(
            new SeasonBrowseQueries.Filter(
                com.seasonplan.season.domain.SeasonPlanStatus.DRAFT, null, null, null),
            actor,
            new QueryPage.Request(1, 0));
    verify(jdbc)
        .query(
            argThat(
                (String sql) -> sql.contains("status in (?)") && sql.contains("and status = ?")),
            any(RowMapper.class),
            aryEq(new Object[] {"ACTIVE", "DRAFT", 2, 0}));
  }
}
