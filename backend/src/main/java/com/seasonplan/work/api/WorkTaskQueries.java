package com.seasonplan.work.api;
import com.seasonplan.work.domain.MagicTaskStatus;
import com.seasonplan.shared.application.QueryPage;
import java.time.Instant;
import java.util.*;
public interface WorkTaskQueries {
    List<TaskFacts> search(UUID planId, MagicTaskStatus status, String talent, String participantId, int limit, int offset);
    QueryPage<TaskFacts> page(UUID planId, MagicTaskStatus status, String talent, String assignee, QueryPage.Request page);
    QueryPage<TaskFacts> overdue(UUID planId, Instant asOf, QueryPage.Request page);
    List<RequiredWorkFacts> requiredWork(UUID planId);
}
