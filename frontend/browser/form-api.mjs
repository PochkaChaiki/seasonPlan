import { installSyntheticApi, planPath, planId, actorId, taskId, assignmentId } from './synthetic-api.mjs';

const timestamp = '2027-03-01T12:00:00Z';
export const formEditToken = '"eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee"';
export const formIncidentId = '44444444-4444-4444-8444-444444444444';
export const formCorrectionId = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa';
export const participantId = 'synthetic-growth-participant';
export const eligibleAccount = { id: 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb', displayName: 'Новая синтетическая фея' };
const pageOf = items => ({ items, hasMore: false });
const fields = (value, names) => Object.fromEntries(names.map(name => [name, value[name] ?? null]));
const planResponse = plan => fields(plan, ['id', 'seasonType', 'targetTerritories', 'timeWindows',
  'naturalPhenomenonParameters', 'targetClimateMetrics', 'status', 'approvalComment',
  'approvalConditions', 'readinessChecklist', 'createdBy', 'updatedBy']);
const assignmentResponse = assignment => fields(assignment, ['id', 'magicTaskId', 'fairyId', 'role', 'talent', 'status']);
const reservationResponse = reservation => fields(reservation, ['id', 'seasonPlanId', 'requestedAmount',
  'confirmedAmount', 'status', 'comment', 'confirmedBy']);
const userResponse = user => fields(user, ['id', 'username', 'displayName', 'roles', 'administrator']);

// A per-test, in-memory server boundary. Reads use stored command data, never DOM
// values. This proves browser contracts, not backend validation or DB durability.
export async function installFormApi(page, role, options = {}) {
  const base = await installSyntheticApi(page, role, { prerequisites: 'eligible', status: 'APPROVED' });
  const attempts = [];
  const persisted = [];
  let rejection;
  let plan = { ...base.fixtures.plan, status: options.planStatus ?? 'APPROVED',
    timeWindows: [structuredClone(base.fixtures.task.timeWindow)],
    targetClimateMetrics: structuredClone(base.fixtures.plan.targetClimateMetrics) };
  let material;
  let tasks = [structuredClone(base.fixtures.task), structuredClone(base.fixtures.pollenTask)];
  if (options.conditionEvidence) plan.approvalConditions = [{ key: 'synthetic-contour', displayText: 'Синтетический контур',
    evidenceRequirement: 'Акт проверки', ownerRole: 'TALENT_COORDINATOR' }];
  let assignments = [
    ...(options.activeRitual || options.execution || options.planStatus === 'ACTIVE' ? [{ id: assignmentId, magicTaskId: taskId, fairyId: participantId,
      role: 'RITUAL_LEAD', talent: 'GROWTH', status: 'CONFIRMED', confirmedAt: timestamp }] : []),
    ...base.fixtures.supportingAssignments.map(item => ({ ...item, confirmedAt: timestamp }))
  ];
  let accountAvailable = true;
  const localTask = ({ start, end }) => ({ start: start.replace(/Z$/, ''), end: end.replace(/Z$/, '') });
  tasks = tasks.map(task => ({ ...task, timeWindow: localTask(task.timeWindow) }));
  let participants = [{ id: participantId, displayName: 'Синтетический участник', talents: ['GROWTH'],
    availability: [tasks[0].timeWindow] },
    ...base.fixtures.supportingAssignments.map(item => ({ id: item.fairyId, displayName: `Синтетический помощник ${item.role}`,
      talents: [item.talent], availability: [structuredClone(base.fixtures.pollenTask.timeWindow)] }))];
  let incidents = [{ id: formIncidentId, seasonPlanId: planId, type: 'CLIMATE', severity: 'LOW',
    status: options.incidentStatus ?? 'OPEN', cause: 'Проверка контура', consequences: 'Остановка', openedBy: actorId, openedAt: timestamp }];
  let corrections = options.correction ? [{ id: formCorrectionId, seasonPlanId: planId, incidentId: null,
    deduplicationKey: 'synthetic-correction', description: 'Проверить контур', owner: actorId,
    deadline: '2027-03-02T12:00:00Z', status: 'OPEN', cancellationReason: null }] : [];
  const history = [];
  const reviewHistory = [];
  const measurements = [];
  const reports = [];
  const completedRitual = options.planStatus === 'ACTIVE';
  const sessions = options.activeRitual || completedRitual ? [{ id: 'cccccccc-cccc-4ccc-8ccc-cccccccccccc', seasonPlanId: planId,
    attempt: 1, starter: actorId, startedAt: timestamp, completedAt: completedRitual ? timestamp : null,
    result: completedRitual ? 'SUCCESS' : null, failureCode: null, failureMessage: null,
    participants: assignments.filter(item => item.status === 'CONFIRMED').map(({ fairyId, role, confirmedAt }) => ({ fairyId, role, confirmedAt })),
    events: completedRitual ? structuredClone(base.fixtures.successfulRitual.events) : [] }] : [];
  let reservation = { ...base.fixtures.reservation, status: options.pendingReservation ? 'PENDING' : 'CONFIRMED',
    confirmedAmount: options.pendingReservation ? null : 100, comment: null, confirmedBy: options.pendingReservation ? null : actorId,
    unresolvedOperation: false };
  let authoritativeConfirmed = reservation.status === 'CONFIRMED' ? structuredClone(reservation) : null;
  let amendmentCount = 0;
  let usage = null;
  const users = [{ id: actorId, username: 'synthetic-user', displayName: 'Синтетическая фея', roles: [role], administrator: true, enabled: true }];
  const passwords = new Map([['synthetic-user', 'synthetic-password-12']]);
  let authenticated = !options.loggedOut;
  let currentUser = users[0];
  const metricFact = observation => {
    const id = `55555555-5555-4555-8555-${String(measurements.length + 1).padStart(12, '0')}`;
    const metric = { id, seasonPlanId: planId, definition: observation.metric.toUpperCase(),
      unit: observation.unit, value: observation.value, source: observation.source,
      sourceEventId: observation.eventId, observedAt: observation.observedAt,
      target: plan.targetClimateMetrics[observation.metric], tolerance: 2 };
    const evidence = { metricId: id, observation: structuredClone(observation), actorId, receivedAt: timestamp,
      targetRevision: 1, ruleVersion: 'synthetic-rule-v1', policyVersion: 'synthetic-policy-v1' };
    const fact = { metric, evidence };
    measurements.push({ ...fact, assessment: { score: Number((Math.abs(metric.value - metric.target) / metric.tolerance).toFixed(4)), deviating: false, critical: false } });
    return fact;
  };
  await page.route(url => url.origin === 'http://127.0.0.1:4175' && url.pathname.startsWith('/api/'), async route => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname.slice(4);
    const method = request.method();
    const reply = (json, status = 200, headers) => route.fulfill({ json, status, headers });
    const deactivation = /^\/admin\/users\/([^/]+)\/deactivate$/.exec(path);
    const signedIn = authenticated && currentUser.enabled;
    if (method === 'GET') {
      if (path === '/auth/me') return signedIn ? reply(userResponse(currentUser)) : reply({ code: 'UNAUTHENTICATED' }, 401);
      if (path === '/admin/users') {
        if (!signedIn) return reply({ code: 'UNAUTHENTICATED' }, 401);
        if (!currentUser.administrator) return reply({ code: 'ACCESS_DENIED' }, 403);
        const limit = Number(url.searchParams.get('limit') ?? 50);
        const offset = Number(url.searchParams.get('offset') ?? 0);
        if (!Number.isInteger(limit) || limit < 1 || limit > 100 || !Number.isInteger(offset) || offset < 0 || offset > 100000) {
          return reply({ code: 'VALIDATION_FAILED' }, 400);
        }
        const sorted = [...users].sort((a, b) => a.username.localeCompare(b.username) || a.id.localeCompare(b.id));
        return reply({ items: sorted.slice(offset, offset + limit).map(user => ({ ...userResponse(user), enabled: user.enabled })),
          hasMore: sorted.length > offset + limit });
      }
      if (path === planPath) return reply(planResponse(plan), 200, { ETag: formEditToken });
      if (path === `${planPath}/review-history`) return reply(reviewHistory);
      if (path === `${planPath}/readiness`) {
        const errors = { ...(assignments.some(item => item.magicTaskId === taskId && item.status === 'CONFIRMED' && item.confirmedAt) ? {} : { [`assignment:${taskId}`]: ['readiness requirement is not satisfied'] }),
          ...(reservation.status === 'CONFIRMED' ? {} : { 'pollen-confirmed': ['readiness requirement is not satisfied'] }) };
        return reply({ ready: Object.keys(errors).length === 0, errors });
      }
      if (path === `${planPath}/reports/page`) return reply(pageOf([...reports].reverse()));
      if (/\/reports\/versions\/\d+\/kpis$/.test(path)) return reply({ code: 'REPORT_POLICY_UNAVAILABLE' }, 503);
      if (/\/reports\/versions\/\d+$/.test(path)) return reply(reports.find(report => report.version === Number(path.split('/').at(-1))));
      if (path === `${planPath}/ritual-sessions`) return reply(sessions);
      if (path === `${planPath}/pollen-resources`) return reply({ planId, materialRevision: 1, latest: reservation,
        authoritativeConfirmed, unresolvedOperationId: null });
      if (path === `${planPath}/pollen-usage`) return usage ? reply(usage) : reply({}, 404);
      if (path === `${planPath}/material-history`) return reply(material ? [{ seasonPlanId: planId,
        stamp: { number: 1, reason: 'CREATED', actorId, capturedAt: timestamp }, material }] : []);
      if (path === `${planPath}/tasks/page`) return reply(pageOf(tasks));
      const assignmentTask = tasks.find(task => path === `/tasks/${task.id}/assignments`);
      if (assignmentTask) return reply(assignments.filter(item => item.magicTaskId === assignmentTask.id).map(assignmentResponse));
      if (path === `${planPath}/task-creation-options`) return reply({ categories: ['POLLEN', 'WEATHER'] });
      if (path === '/work-participants/registration/eligible-accounts') return reply(pageOf(accountAvailable ? [eligibleAccount] : []));
      if (path === '/work-participants') return reply(participants);
      if (path.startsWith('/work-participants/')) {
        const person = participants.find(participant => path === `/work-participants/${encodeURIComponent(participant.id)}`);
        return person ? reply(person) : reply({}, 404);
      }
      if (path === `${planPath}/incidents/page`) return reply(pageOf(incidents.filter(incident =>
        (!url.searchParams.get('severity') || incident.severity === url.searchParams.get('severity'))
        && (!url.searchParams.get('status') || incident.status === url.searchParams.get('status')))));
      if (path === `${planPath}/corrections`) return reply(corrections);
      if (path === `${planPath}/response-history/page`) return reply(pageOf(history));
      if (path === `${planPath}/measurements/page`) return reply(pageOf(measurements));
      return route.fallback();
    }
    const supported = ['/season-plans', planPath, `/tasks/${taskId}`, `${planPath}/tasks`,
      `/tasks/${taskId}/assignments`, '/work-participants', `${planPath}/response-commands`,
      `${planPath}/measurements`, `${planPath}/measurement-imports`, '/admin/users',
      '/auth/me/credentials', '/auth/login', '/auth/logout', `${planPath}/approve`, `${planPath}/return`,
      `${planPath}/reports`, `${planPath}/reports/presentation`,
      ...(sessions[0] ? [`/ritual-sessions/${sessions[0].id}/events`, `/ritual-sessions/${sessions[0].id}/finish`] : []),
      `${planPath}/pollen-reservations`, `/pollen-reservations/${reservation.id}/confirm`,
      `/pollen-reservations/${reservation.id}/reject`, `${planPath}/pollen-reservations/${reservation.id}/amend`,
      `${planPath}/pollen-consumption`, ...(options.execution ? [`/tasks/${taskId}/execution`] : []),
      ...(options.conditionEvidence ? [`${planPath}/approval-conditions/synthetic-contour/evidence`] : [])].includes(path) || deactivation !== null;
    const expectedMethod = path === planPath || path === `/tasks/${taskId}` ? 'PATCH'
      : path === '/auth/me/credentials' ? 'PUT' : 'POST';
    if (!supported || method !== expectedMethod) return route.fallback();
    const body = path === '/auth/login' ? Object.fromEntries(new URLSearchParams(request.postData()))
      : path === '/auth/logout' ? null : structuredClone(request.postDataJSON());
    const attempt = { path, method, body, csrf: request.headers()['x-xsrf-token'], editToken: request.headers()['if-match'] };
    attempts.push(attempt);
    if (deactivation || path === '/admin/users' || path === '/auth/me/credentials') {
      if (attempt.csrf !== 'synthetic-csrf') return reply({ code: 'CSRF_INVALID' }, 403);
      if (!signedIn) return reply({ code: 'UNAUTHENTICATED' }, 401);
      if ((deactivation || path === '/admin/users') && !currentUser.administrator) return reply({ code: 'ACCESS_DENIED' }, 403);
    }
    if (deactivation) {
      if (body?.confirmed !== true) return reply({ code: 'VALIDATION_FAILED' }, 400);
      const target = users.find(user => user.id === deactivation[1]);
      if (!target) return reply({ code: 'ACCOUNT_NOT_FOUND' }, 404);
      if (target === currentUser || target.administrator) return reply({ code: 'ACCOUNT_PROTECTED' }, 409);
      if (target.enabled) {
        target.enabled = false;
        persisted.push(structuredClone(attempt));
      }
      return route.fulfill({ status: 204 });
    }
    if (rejection?.path === path) {
      const { field, message } = rejection;
      rejection = null;
      return reply({ message, errors: { [field]: [message] } }, 400);
    }
    let result;
    if (path === `/tasks/${taskId}/execution`) {
      result = { request: { ...body, taskId }, actorId, recordedAt: timestamp, provenance: 'AUTHENTICATED_COMMAND_V1',
        policyVersion: 'synthetic-v1', participants: structuredClone(assignments) };
    } else if (path.endsWith('/approval-conditions/synthetic-contour/evidence')) {
      result = { approvalId: 'dddddddd-dddd-4ddd-8ddd-dddddddddddd', conditionKey: 'synthetic-contour',
        evidenceReference: body.evidenceReference, policyVersion: 'synthetic-v1', actorId, recordedAt: timestamp };
    } else if (path === `${planPath}/approve` || path === `${planPath}/return`) {
      plan = { ...plan, status: path.endsWith('/approve') ? 'APPROVED' : 'DRAFT', approvalComment: body.comment,
        approvalConditions: body.conditions ?? [] };
      reviewHistory.push({ id: 'dddddddd-dddd-4ddd-8ddd-dddddddddddd', action: path.endsWith('/approve') ? 'SEASON_PLAN_APPROVED' : 'SEASON_PLAN_RETURNED',
        actorId, createdAt: timestamp, comment: body.comment });
      result = planResponse(plan);
    } else if (path === `${planPath}/reports` || path === `${planPath}/reports/presentation`) {
      const source = reports.find(report => report.id === body.sourceReportId);
      if (path.endsWith('/presentation') && !source) return reply({ message: 'report not found' }, 404);
      result = { ...structuredClone(base.fixtures.report), id: `88888888-8888-4888-8888-${String(reports.length + 1).padStart(12, '0')}`,
        status: 'DRAFT', title: body.title, version: reports.length + 1,
        blockers: [...(completedRitual ? [] : ['ritual-success']), 'completed-tasks', 'climate-metrics', 'pollen-totals'],
        snapshot: source ? structuredClone(source.snapshot) : {
          seasonType: plan.seasonType, catalogVersion: 'synthetic-v1', materialRevision: plan.materialRevision,
          territories: structuredClone(plan.targetTerritories), phenomena: structuredClone(plan.naturalPhenomenonParameters),
          targets: structuredClone(plan.targetClimateMetrics),
          tasks: structuredClone(tasks.map(task => ({ id: task.id, title: task.title, completed: false, participants: [] }))),
          metrics: structuredClone(measurements.map(item => item.metric)), incidents: structuredClone(incidents),
          actions: structuredClone(corrections), rituals: structuredClone(sessions), pollen: structuredClone(usage ?? {}) } };
      reports.push(result);
    } else if (path.startsWith('/ritual-sessions/')) {
      const session = sessions[0];
      if (path.endsWith('/events')) session.events.push({ ...body, occurredAt: timestamp, actorId });
      else Object.assign(session, body, { completedAt: timestamp, result: body.failureCode ? 'FAILED' : 'SUCCESS' });
      result = session;
    } else if (path === `${planPath}/pollen-reservations`) {
      reservation = { ...reservation, requestedAmount: body.requestedAmount, confirmedAmount: null, status: 'PENDING' };
      result = reservationResponse(reservation);
    } else if (path === `/pollen-reservations/${reservation.id}/confirm`) {
      reservation = { ...reservation, status: 'CONFIRMED', confirmedAmount: body.confirmedAmount, comment: body.comment, confirmedBy: actorId };
      authoritativeConfirmed = structuredClone(reservation);
      result = reservationResponse(reservation);
    } else if (path === `/pollen-reservations/${reservation.id}/reject`) {
      reservation = { ...reservation, status: 'REJECTED', confirmedAmount: null, comment: body.comment, confirmedBy: actorId };
      result = reservationResponse(reservation);
    } else if (path.endsWith('/amend')) {
      if (reservation.status !== 'CONFIRMED') return reply({ message: 'Pollen amendment not permitted' }, 403);
      amendmentCount += 1;
      reservation = { ...reservation, id: `99999999-9999-4999-8999-${String(amendmentCount).padStart(12, '0')}`,
        requestedAmount: body.requestedAmount, status: 'PENDING', confirmedAmount: null, comment: null, confirmedBy: null };
      result = { operation: { id: body.operationId, planId, materialRevision: 1, kind: 'AMEND', state: 'APPLIED',
        createdAt: timestamp, reservationId: reservation.id, policyVersion: 'synthetic-v1', capabilityVersion: 'synthetic-v1' }, reservation };
    } else if (path === `${planPath}/pollen-consumption`) {
      usage = { reservationId: reservation.id, actualGrams: body.grams, confirmedGrams: reservation.confirmedAmount, sourceVersion: 'synthetic-v1' };
      result = usage;
    } else if (path === '/season-plans' || path === planPath) {
      material = structuredClone(body);
      plan = { ...plan, ...body, status: 'DRAFT' };
      delete plan.schedule;
      result = planResponse(plan);
    } else if (path === `/tasks/${taskId}` || path === `${planPath}/tasks`) {
      const creating = path === `${planPath}/tasks`;
      const id = creating ? `33333333-3333-4333-8333-${String(tasks.length + 1).padStart(12, '0')}` : taskId;
      result = { ...body, id, seasonPlanId: planId };
      tasks = creating ? [...tasks, result] : tasks.map(task => task.id === id ? result : task);
    } else if (path === `/tasks/${taskId}/assignments`) {
      const assignment = { ...body, id: assignmentId, magicTaskId: taskId, confirmedAt: null };
      assignments.push(assignment);
      result = assignmentResponse(assignment);
    } else if (path === '/work-participants') {
      if (!accountAvailable || body.accountId !== eligibleAccount.id) return reply({ code: 'VALIDATION_FAILED' }, 400);
      accountAvailable = false;
      result = body.participant;
      participants.push(result);
    } else if (path === `${planPath}/measurements`) result = metricFact(body);
    else if (path === `${planPath}/measurement-imports`) result = body.observations.map(metricFact);
    else if (path === `${planPath}/response-commands`) {
      let incident = incidents.find(item => item.id === body.incidentId);
      let correction = corrections.find(item => item.id === body.actionId);
      if (body.kind === 'REGISTER') {
        incident = { id: `44444444-4444-4444-8444-${String(incidents.length + 1).padStart(12, '0')}`, seasonPlanId: planId, type: body.type, severity: 'LOW', status: 'OPEN',
          cause: body.cause, consequences: body.consequences, openedBy: actorId, openedAt: timestamp };
        incidents.push(incident);
      } else if (body.kind === 'CREATE_CORRECTION') {
        correction = { id: formCorrectionId, seasonPlanId: planId, incidentId: body.incidentId,
          description: body.description, owner: body.owner, deadline: body.deadline, status: 'OPEN',
          deduplicationKey: body.operationId, cancellationReason: null };
        corrections.push(correction);
      } else if (body.kind === 'PROGRESS') {
        correction.status = body.progress; correction.cancellationReason = body.reason;
      } else if (body.kind === 'CLASSIFY') incident.severity = body.severity;
      else incident.status = body.kind === 'RESOLVE' ? 'RESOLVED' : 'OPEN';
      result = { command: body, actorId, recordedAt: timestamp, policyVersion: 'synthetic-response-v1',
        incident: incident ?? null, correction: correction ?? null };
      history.push(structuredClone(result));
    } else if (path === '/admin/users') {
      result = { id: 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb', username: body.username,
        displayName: body.displayName, roles: body.roles, enabled: true };
      users.push({ ...result, administrator: false });
      passwords.set(body.username, body.password);
    } else if (path === '/auth/login') {
      const user = users.find(user => user.username === body.username);
      if (!user?.enabled || passwords.get(body.username) !== body.password) return reply({ message: 'Неверные учётные данные.' }, 401);
      currentUser = user; authenticated = true; result = userResponse(user);
    } else if (path === '/auth/me/credentials') {
      if (passwords.get(currentUser.username) !== body.currentPassword) return reply({ message: 'Неверный текущий пароль.' }, 400);
      passwords.delete(currentUser.username);
      currentUser.username = body.username;
      passwords.set(body.username, body.newPassword);
      authenticated = false; result = {};
    } else { authenticated = false; result = {}; }
    // Snapshot once: later transitions cannot rewrite the recorded evidence.
    persisted.push(structuredClone(attempt));
    if (path === '/auth/me/credentials' || path === '/auth/logout') return route.fulfill({ status: 204 });
    return reply(result, path === '/admin/users' ? 201 : 200,
      path === '/season-plans' || path === planPath ? { ETag: formEditToken } : undefined);
  });
  const { task, pollenTask } = base.fixtures;
  const fixtures = { ...base.fixtures, task: { ...task, timeWindow: localTask(task.timeWindow) },
    pollenTask: { ...pollenTask, timeWindow: localTask(pollenTask.timeWindow) } };
  return { ...base, fixtures, attempts, persisted, expireSession: () => { authenticated = false; },
    rejectNext: (path, field, message) => { rejection = { path, field, message }; } };
}
