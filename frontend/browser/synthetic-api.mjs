export const planId = '11111111-1111-4111-8111-111111111111';
export const actorId = '22222222-2222-4222-8222-222222222222';
export const planPath = `/season-plans/${planId}`;
export const assignmentId = '77777777-7777-4777-8777-777777777777';
export const pollenTaskId = '33333333-3333-4333-8333-333333333334';
export const taskId = '33333333-3333-4333-8333-333333333333';
const incidentId = '44444444-4444-4444-8444-444444444444';
const metricId = '55555555-5555-4555-8555-555555555555';
const timestamp = '2027-03-01T12:00:00Z';
const pageOf = items => ({ items, hasMore: false });
const apiUrl = url => url.origin === 'http://127.0.0.1:4175' && url.pathname.startsWith('/api/');

// Synthetic contracts only. Unknown requests fail closed; nothing reaches a backend.
export async function installSyntheticApi(page, role = 'CHIEF_GUARDIAN', options = {}) {
  const writes = [];
  const eligible = options.prerequisites === 'eligible';
  const blocked = options.prerequisites === 'blocked';
  const completed = !!options.reportStatus;
  const assignment = () => ({ id: assignmentId, magicTaskId: taskId, fairyId: actorId, role: 'RITUAL_LEAD', talent: 'GROWTH',
    status: proposed() ? 'PROPOSED' : 'CONFIRMED', confirmedAt: proposed() ? null : timestamp });
  const proposed = () => options.assignmentState ? !options.assignmentState.confirmed
    : options.proposedAssignment || role === 'FAIRY_PARTICIPANT';
  const assignmentList = () => {
    const item = assignment();
    return { id: item.id, magicTaskId: item.magicTaskId, fairyId: item.fairyId,
      role: item.role, talent: item.talent, status: item.status };
  };
  const supportingAssignments = ['RITUAL_LEAD', 'WEATHER_WEAVER'].map((role, index) => ({
    id: `77777777-7777-4777-8777-77777777777${index + 8}`, magicTaskId: pollenTaskId,
    fairyId: `synthetic-support-${index + 1}`, role, talent: 'GROWTH', status: 'CONFIRMED'
  }));
  const ritualParticipants = [assignment(), ...supportingAssignments].map(({ fairyId, role }) => ({ fairyId, role, confirmedAt: timestamp }));
  // Pin the synthetic execution rule to one required completion event.
  const successfulRitual = { id: 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb', seasonPlanId: planId,
    attempt: 1, result: 'SUCCESS', startedAt: timestamp, completedAt: timestamp, starter: actorId,
    participants: ritualParticipants, events: [{ occurredAt: timestamp, type: 'LAUNCH_VALIDATED', payload: 'Контур проверен', actorId }] };
  const reservation = { id: '99999999-9999-4999-8999-999999999999', seasonPlanId: planId,
    status: options.pendingReservation ? 'PENDING' : 'CONFIRMED', materialRevision: 1,
    requestedAmount: 100, confirmedAmount: options.pendingReservation ? null : 100 };
  const plan = { id: planId, createdBy: actorId, seasonType: 'SPRING', status: options.status ?? 'ACTIVE',
    targetTerritories: ['Северный лес'], timeWindows: [], targetClimateMetrics: { temperature: 18, humidity: 60, pollen_density: 2 },
    naturalPhenomenonParameters: {}, materialRevision: 1,
    readinessChecklist: eligible || blocked ? [{ key: 'contour', complete: true }] : [], approvalConditions: [] };
  let measurements = completed ? [['temperature', 'CELSIUS'], ['humidity', 'PERCENT'], ['pollen_density', 'G_PER_M3']]
    .map(([key, unit], index) => {
      const metric = { id: `55555555-5555-4555-8555-55555555555${index}`, seasonPlanId: planId,
        definition: key.toUpperCase(), unit, value: plan.targetClimateMetrics[key], target: plan.targetClimateMetrics[key],
        tolerance: 2, source: 'synthetic-final', sourceEventId: `final-${index}`, observedAt: timestamp };
      const observation = { territory: plan.targetTerritories[0], metric: key, unit, value: metric.value,
        source: metric.source, eventId: metric.sourceEventId, sourceVersion: 'synthetic-v1', observedAt: timestamp };
      return { metric, evidence: { metricId: metric.id, observation, actorId, receivedAt: timestamp,
        targetRevision: 1, ruleVersion: 'synthetic-rule-v1', policyVersion: 'synthetic-policy-v1' },
      assessment: { score: 0, deviating: false, critical: false } };
    }) : [];
  const report = { id: '88888888-8888-4888-8888-888888888888', seasonPlanId: planId,
    version: 1, title: 'Синтетические итоги', status: options.reportStatus,
    blockers: blocked ? ['critical-incidents'] : [], createdBy: actorId, createdAt: timestamp,
    approvedBy: options.reportStatus === 'APPROVED' ? actorId : null,
    approvedAt: options.reportStatus === 'APPROVED' ? timestamp : null,
    snapshot: { seasonType: 'SPRING', catalogVersion: 'synthetic-v1', materialRevision: 1,
      territories: structuredClone(plan.targetTerritories), phenomena: structuredClone(plan.naturalPhenomenonParameters),
      targets: structuredClone(plan.targetClimateMetrics),
      tasks: completed ? [{ id: taskId, title: 'Подготовить северную поляну', completed: true,
        participants: [{ assignmentId, participantId: actorId, role: 'RITUAL_LEAD', confirmedAt: timestamp }] }] : [],
      metrics: structuredClone(measurements.map(item => item.metric)),
      incidents: blocked ? [{ id: incidentId, severity: 'CRITICAL', status: 'OPEN' }] : [], actions: [],
      rituals: completed ? [successfulRitual] : [],
      pollen: completed ? { reservationId: reservation.id, actualGrams: 75, confirmedGrams: 100, sourceVersion: 'synthetic-v1' } : {} } };
  const incident = { id: incidentId, seasonPlanId: planId, type: 'RITUAL',
    severity: 'CRITICAL', status: 'OPEN', cause: 'Синтетический сбой контура',
    consequences: 'Остановка подготовки', openedBy: actorId, openedAt: timestamp };
  const task = { id: taskId, seasonPlanId: planId, title: 'Подготовить северную поляну',
    description: 'Синтетическая обязательная задача', category: 'WEATHER', requiredTalent: 'GROWTH',
    status: completed ? 'COMPLETED' : 'READY', timeWindow: { start: timestamp, end: '2027-03-02T12:00:00Z' } };
  const pollenTask = { ...task, id: pollenTaskId, title: 'Подготовить запас пыльцы', category: 'POLLEN' };
  if (completed) report.snapshot.tasks.push({ id: pollenTask.id, title: pollenTask.title, completed: true,
    participants: supportingAssignments.map(item => ({ assignmentId: item.id, participantId: item.fairyId,
      role: item.role, confirmedAt: timestamp })) });
  await page.unroute(apiUrl);
  await page.route(apiUrl, async route => {
    const critical = options.critical ?? !eligible;
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname.replace(/^\/api/, '');
    const reply = (json, status = 200) => route.fulfill({ status, json });
    if (path === '/auth/csrf') return reply({ token: 'synthetic-csrf', headerName: 'X-XSRF-TOKEN' });
    if (path === '/auth/me') return reply({ id: options.sessionActorId ?? actorId, displayName: 'Синтетическая фея', roles: [role] });
    if (request.method() !== 'GET') {
      writes.push({ path, body: request.postDataJSON(), csrf: request.headers()['x-xsrf-token'] });
      if (path === `/tasks/${taskId}/assignments/${assignmentId}/confirm` && request.method() === 'POST'
        && role === 'FAIRY_PARTICIPANT' && options.assignmentState) {
        options.assignmentState.confirmed = true;
        return reply(assignment());
      }
      if (path === `${planPath}/measurements` && request.method() === 'POST' && role === 'CLIMATE_BALANCER') {
        const body = request.postDataJSON();
        const metric = { id: metricId, seasonPlanId: planId, definition: 'TEMPERATURE', unit: body.unit,
          value: body.value, source: body.source, sourceEventId: body.eventId, observedAt: body.observedAt,
          target: 18, tolerance: 2 };
        const evidence = { metricId, observation: body, actorId, receivedAt: timestamp,
          targetRevision: 1, ruleVersion: 'synthetic-rule-v1', policyVersion: 'synthetic-policy-v1' };
        measurements = [{ metric, evidence, assessment: { score: 0.25, deviating: false, critical: false } }];
        return reply({ metric, evidence });
      }
      throw new Error(`Unexpected synthetic write: ${request.method()} ${path}`);
    }
    if (path === '/notifications') {
      if (role === 'FAIRY_PARTICIPANT') return reply([{ eventId: assignmentId, seasonPlanId: planId,
        eventType: 'ASSIGNMENT_CONFIRMATION_REQUESTED', occurredAt: timestamp,
        message: 'A task assignment was proposed for your confirmation' }]);
      const actual = options.pollenActualGrams;
      const keys = [...(actual >= 80 ? ['80'] : []), ...(actual >= 100 ? ['100'] : []), ...(actual > 100 ? ['OVER_100'] : [])];
      return reply(keys.map(key => ({ eventId: `pollen:${reservation.id}:${key}:synthetic-consumption`,
        seasonPlanId: planId, eventType: `POLLEN_${key}`, occurredAt: timestamp,
        message: `Расход пыльцы: ${actual} / 100 g` })));
    }
    if (path === '/season-plans/search') return reply(pageOf([{
      id: plan.id, seasonType: plan.seasonType, status: plan.status, createdBy: plan.createdBy,
      updatedBy: plan.createdBy, createdAt: timestamp, updatedAt: timestamp, materialRevision: plan.materialRevision
    }]));
    if (path === planPath) return reply(plan);
    if (path === `${planPath}/dashboard`) return reply({ season: plan, hasCriticalIncident: critical,
      activeIncidents: pageOf(critical ? [incident] : []), overdueTasks: pageOf(completed ? [] : [task]),
      latestMetrics: [{ metric: { id: metricId, definition: 'TEMPERATURE', unit: 'CELSIUS',
        value: options.dashboardValue ?? 18 }, assessment: { critical: false } }] });
    if (path === `${planPath}/tasks/page`) return reply(pageOf([task, pollenTask]));
    if (path === `/tasks/${taskId}/assignments`) return reply(eligible || blocked || role === 'FAIRY_PARTICIPANT' ? [assignmentList()] : []);
    if (path === `/tasks/${pollenTaskId}/assignments`) return reply(supportingAssignments);
    if (path === `${planPath}/readiness`) return reply({ ready: eligible && !completed && !critical && !options.pendingReservation && !proposed(),
      errors: Object.fromEntries([...(critical ? ['critical-incident'] : []), ...(completed ? [`task:${taskId}`] : []),
        ...(options.pendingReservation ? ['pollen-confirmed'] : []),
        ...(proposed() ? [`assignment:${taskId}`] : [])]
        .map(key => [key, ['readiness requirement is not satisfied']])) });
    if (path === `${planPath}/review-history`) return reply([]);
    if (path === `${planPath}/pollen-resources`) return reply({ planId, materialRevision: 1,
      latest: eligible || blocked ? reservation : { ...reservation, status: 'PENDING', confirmedAmount: null },
      authoritativeConfirmed: (eligible || blocked) && !options.pendingReservation ? reservation : null, unresolvedOperationId: null });
    if (path === '/pollen-capacity') return reply({ availableGrams: 250, version: 'synthetic-v1' });
    if (path === `${planPath}/pollen-usage`) return completed || options.pollenActualGrams != null ? reply({ reservationId: reservation.id, actualGrams: options.pollenActualGrams ?? 75, confirmedGrams: 100, sourceVersion: 'synthetic-v1' }) : reply({}, 404);
    if (path === `${planPath}/ritual-sessions`) return reply(options.sessions ?? (completed ? [successfulRitual] : []));
    if (path === `${planPath}/task-creation-options`) return reply({ categories: ['POLLEN', 'WEATHER'] });
    if (path === `${planPath}/required-work`) return reply([]);
    if (path === `${planPath}/incidents/page`) return reply(pageOf(!critical
      || url.searchParams.get('status') === 'IN_PROGRESS' ? [] : [incident]));
    if (path === `${planPath}/response-history/page`) return reply(pageOf([]));
    if (path === `${planPath}/corrections`) return reply([]);
    if (path === '/work-participants') return reply([]);
    if (path.startsWith('/work-participants/')) return reply({}, 404);
    if (path === '/reference/metrics') return reply([{ key: 'temperature', unit: 'CELSIUS' }]);
    if (path === `${planPath}/measurements/page`) return reply(pageOf(measurements));
    if (path === `${planPath}/reports/page`) return reply(pageOf(options.reportStatus ? [report] : []));
    if (path === `${planPath}/reports/versions/1`) return reply(report);
    if (path === `${planPath}/reports/versions/1/kpis`) return reply({ code: 'REPORT_POLICY_UNAVAILABLE' }, 503);
    if (path === `${planPath}/reports/comparison`) return reply([]);
    if (path === '/audit-log') return reply(pageOf([{ id: '66666666-6666-4666-8666-666666666666',
      createdAt: timestamp, actorId, action: 'SEASON_PLAN_CREATED', seasonPlanId: planId,
      objectId: planId, comment: 'Проверка синтетического плана', payloadHash: 'synthetic-hash' }]));
    throw new Error(`Unexpected synthetic read: ${path}`);
  });
  // Only this test server is allowed, including for non-API resources.
  // Other loopback ports (including a real backend) are blocked too.
  await page.route(url => url.origin !== 'http://127.0.0.1:4175', route => route.abort('blockedbyclient'));
  return { writes, fixtures: { plan, report, reservation, task, pollenTask, successfulRitual, supportingAssignments } };
}


// TC-05-6 uses the same confirmed participation and completion rule as readiness.
export function ritualHistorySessions(successfulRitual) {
  const protocol = (hour, completed) => [
    { occurredAt: `2027-03-01T${hour}:10:00Z`, type: 'PREPARED', payload: 'Контур проверен', actorId },
    ...(completed ? [{ occurredAt: `2027-03-01T${hour}:20:00Z`, type: 'LAUNCH_VALIDATED', payload: 'Запуск подтверждён', actorId }] : [])
  ];
  return [
    { ...structuredClone(successfulRitual), id: 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa', attempt: 1,
      result: 'FAILED', startedAt: timestamp, completedAt: '2027-03-01T12:30:00Z', events: protocol('12', false),
      failureCode: 'CONTOUR_UNSTABLE', failureMessage: 'Контур нестабилен. Требуется проверка.' },
    { ...structuredClone(successfulRitual), attempt: 2, startedAt: '2027-03-01T13:00:00Z',
      completedAt: '2027-03-01T13:30:00Z', events: protocol('13', true) }
  ];
}
