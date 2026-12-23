import { isDeepStrictEqual } from 'node:util';
import { assessWrite, isId } from './profile.mjs';

// Runs in the document. React navigation stays in this clock domain. No route interception,
// fetch substitution, clock overrides or server response timings stand in for the UI timer.
function armTimer(element, { row, control, territory, path }) {
  const one = selector => document.querySelector(selector);
  const shown = node => Boolean(node?.getClientRects().length);
  const enabled = node => shown(node) && !node.matches(':disabled');
  const root = `/season-plans/${control?.planId}`;
  const text = node => node?.innerText.trim().replace(/\s+/g, ' ');
  const matches = (nodes, expected, fields) => nodes.length === expected.length && expected.every(
    ([title, status], i) => shown(nodes[i]) && fields(nodes[i]).every((field, j) => field === [title, status][j]));
  const workspacePlanReady = section => enabled(one(`.plan-workspace-nav .plan-tabs a[href="${root}/${section}"]`))
    && enabled(one(`.plan-workspace-nav .plan-context a[href="${root}"]`))
    && !one('.plan-workspace-nav [role=alert]');
  let taskEvidence;
  const taskControlsReady = (workspace, rows) => {
    if (!taskEvidence || !workspacePlanReady('tasks') || !shown(workspace.querySelector('thead'))
      || !enabled(one('.work-filters select')) || ![...workspace.querySelectorAll('.button-row span')]
        .some(node => text(node) === 'Страница 1') || text(workspace).includes('Требования ещё не загружены.')) return false;
    if (taskEvidence.directory) {
      const selector = [...workspace.querySelectorAll('.work-filters select')]
        .find(node => node.options[0]?.text === 'Все исполнители');
      const options = [...(selector?.options ?? [])].slice(1);
      if (!enabled(selector) || options.length !== taskEvidence.directory.length
        || !taskEvidence.directory.every(({ id, displayName }, i) =>
          options[i].value === id && options[i].text === displayName.replace(/\s+/g, ' ').trim())) return false;
    }
    return rows.every((node, i) => {
      const cell = node.cells[node.cells.length - 2];
      const names = taskEvidence.names[i];
      const labels = [...cell.querySelectorAll('div > span')];
      return text(cell) !== 'Нет данных о назначениях' && (!names || (names.length === labels.length
        && names.every((name, j) => text(labels[j])?.startsWith(`${name.replace(/\s+/g, ' ').trim()} · `))));
    });
  };
  const ready = () => {
    if (row === 'create' || row === 'edit') {
      if (!/^\/season-plans\/[^/]+\/edit$/.test(location.pathname)) return false;
      if (row === 'edit') return text(one('.planning-form [role=status].note')) === 'Черновик сохранён.';
      return one('.planning-form textarea')?.value === territory && enabled(one('.planning-form [type=submit]'));
    }
    if (row === 'dashboard') {
      const item = one(`.plan-list a[href="${root}"]`)?.closest('li');
      const summary = item?.querySelector('.season-summary');
      const blocks = [...(summary?.querySelectorAll('.catalog-grid > section') ?? [])];
      const notices = one('[aria-label="Уведомления"]');
      return location.pathname === '/' && shown(summary) && enabled(summary.querySelector('button'))
        && enabled(one('.season-filters button[type=submit], main form button[type=submit]'))
        && enabled(notices?.querySelector('button')) && !notices.querySelector('[role=alert]')
        && enabled(summary.querySelector(`a[href="${root}/tasks"]`))
        && enabled(summary.querySelector(`a[href="${root}/incidents"]`)) && !one('main [role=status]')
        && ['Активные инциденты', 'Просроченные задачи', 'Последние метрики'].every((name, i) =>
          text(blocks[i]?.querySelector('h3')) === name && [...blocks[i].querySelectorAll('li, p')]
            .some(item => shown(item) && text(item) === control.dashboard[i]));
    }
    if (row === 'card') return location.pathname === root && text(one('.season-detail h1')) === control.title
      && !one('.season-detail > [role=status], .season-detail > section.stack [role=alert]')
      && text(one('.plan-context .pill')) === control.status && enabled(one(`.plan-tabs a[href="${root}/tasks"]`));
    if (row.startsWith('tasks')) {
      const rows = [...document.querySelectorAll('.tasks-workspace tbody tr')];
      const workspace = one('.tasks-workspace');
      return location.pathname === `${root}/tasks` && matches(rows, control.tasks, node => [
        node.cells[node.cells.length - 6]?.firstChild?.textContent.trim(), text(node.cells[node.cells.length - 3])])
        && enabled(one('.work-filters button')) && !workspace.querySelector('[role=alert], [role=status]')
        && (row === 'tasks' || taskControlsReady(workspace, rows));
    }
    const rows = [...document.querySelectorAll('[aria-labelledby=ops-incidents] .ops-record')];
    return location.pathname === `${root}/incidents` && matches(rows, control.incidents, node => [
      text(node.querySelector('h3')), text(node.querySelector('.ops-record-meta strong + span'))])
      && enabled(one('button[aria-label="Обновить операционные данные"]')) && !one('.ops-page .ops-error')
      && (row === 'incidents' || (workspacePlanReady('incidents') && shown(one('#ops-corrections')) && shown(one('.ops-filters summary'))
        && shown(one('.ops-history summary')) && shown(one('aside[aria-label="Критические инциденты"]'))
        && !one('.ops-page [role=status]')));
  };
  window.pr02 = new Promise(resolve => {
    const writing = row === 'create' || row === 'edit';
    const trigger = writing ? element.form : element;
    trigger.addEventListener(writing ? 'submit' : 'click', () => {
      performance.clearResourceTimings();
      const start = performance.now();
      window.pr02Start = start;
      const check = () => { if (ready()) finish(true); };
      const observer = new MutationObserver(check);
      if (row === 'tasks-screen') window.pr02TaskEvidence = evidence => {
        taskEvidence = evidence;
        check();
      };
      observer.observe(document.body, { childList: true, subtree: true, attributes: true, characterData: true });
      const timeout = setTimeout(() => finish(false), 10000);
      function finish(success) {
        const ms = performance.now() - start;
        observer.disconnect();
        delete window.pr02TaskEvidence;
        clearTimeout(timeout);
        const timings = performance.getEntriesByType('resource').filter(entry => {
          const url = new URL(entry.name);
          return entry.startTime >= start && url.origin === location.origin && url.pathname === path
            && !url.searchParams.has('severity');
        });
        resolve({ ms, success: success && ms <= 10000, confirmedId: location.pathname.split('/')[2],
          completedMs: timings.length ? timings[0].responseEnd - start : null });
      }
    }, { once: true, capture: true });
  });
}

async function prepare(page, control, row, territory, editId) {
  const root = `/season-plans/${control?.planId}`;
  const section = row.split('-')[0];
  if (row === 'create' || row === 'edit') {
    await page.goto(row === 'create' ? '/season-plans/new' : `/season-plans/${editId}/edit`);
    await page.getByRole('textbox', { name: 'Целевые территории', exact: true }).fill(territory);
    return { target: page.locator('.planning-form button[type=submit]'),
      path: row === 'create' ? '/api/season-plans' : `/api/season-plans/${editId}`,
      method: row === 'create' ? 'POST' : 'PATCH' };
  }
  if (row === 'dashboard') {
    await page.goto('/profile/security');
    return { target: page.locator('a.workspace-brand'), path: `/api${root}/dashboard` };
  }
  const screen = row.endsWith('-screen');
  await page.goto(screen ? root : row === 'incidents' ? '/incidents' : '/');
  const scope = screen ? '.plan-tabs' : '.plan-list';
  const destination = row === 'card' ? root : `${root}/${section}`;
  return { target: page.locator(`${scope} a[href="${destination}"]`),
    path: `/api${destination}${row === 'card' ? '' : '/page'}` };
}

// Browser-side reread is used only by the synthetic smoke. The live runner uses context.request.
function smokeRead(page, path) {
  return page.evaluate(async path => {
    const response = await fetch(`/api/${path}`, { cache: 'no-store', redirect: 'error' });
    return { status: response.status, etag: response.headers.get('etag'),
      data: response.status === 200 ? await response.json() : null };
  }, path);
}

async function bounded(work) {
  let timeout;
  try { return await Promise.race([work, new Promise(resolve => { timeout = setTimeout(resolve, 10000, null); })]); }
  catch { return null; }
  finally { clearTimeout(timeout); }
}

async function verifyWrite(page, response, event, territory, editId, read) {
  const body = response ? await bounded(response.json()) : null;
  // An optimistic UI can settle before the response's ResourceTiming entry exists.
  const completedMs = event?.completedMs ?? (response && body ? await page.evaluate(url => {
    const entry = performance.getEntriesByName(url, 'resource').find(item => item.startTime >= window.pr02Start);
    return entry ? entry.responseEnd - window.pr02Start : null;
  }, response.url()).catch(() => null) : null);
  const objectId = [editId, body?.id, event?.confirmedId].find(isId);
  const path = `season-plans/${objectId}`;
  const reread = objectId ? await bounded(read(path)) : null;
  const evidence = { objectId: objectId ?? null, completedMs, reread: reread?.status === 200,
    rereadStatus: reread?.status ?? null };
  const fail = reason => ({ ...evidence, outcome: 'FAIL', reason });
  if (event?.success && ((Number.isFinite(completedMs) && completedMs > event.ms) || !response)) {
    return fail('UI confirmed before completed response');
  }
  if (!response) return fail('No completed response to the measured write.');
  const request = response.request();
  const sent = request.postDataJSON();
  // Use the spring form example, with only the action-specific territory changed.
  const fields = { seasonType: 'SPRING', targetTerritories: [territory],
    timeWindows: [['2027-03-01T09:00', '2027-03-05T18:00']], naturalPhenomenonParameters: { blooming: 'early' },
    targetClimateMetrics: { temperature: 12, humidity: 60, pollen_density: 1 } };
  const schedule = {
    seasonPeriod: ['2027-03-01T00:00', '2027-06-01T00:00'],
    launchWindow: fields.timeWindows[0],
    completionWindow: ['2027-05-30T09:00', '2027-05-31T18:00']
  };
  const matchesFields = plan => Object.entries(fields).every(([key, value]) =>
    isDeepStrictEqual(normalize(plan)[key], value));
  const assessment = assessWrite({ ...event, completedMs, expected: { ...fields, status: 'DRAFT' },
    expectedId: editId, before: request.headers()['if-match'], status: response.status(), response: normalize(body),
    etag: response.headers().etag, readback: normalize(reread?.data), readbackEtag: reread?.etag,
    requestMatches: matchesFields(sent) });
  if (assessment.outcome !== 'PASS') return { ...evidence, ...assessment };
  if (!isDeepStrictEqual(normalizeSchedule(sent?.schedule), schedule)) {
    return fail('Submitted schedule did not match the expected schedule.');
  }
  // Detail omits the schedule. Bracket history with detail reads at the completed ETag.
  const history = await bounded(read(`${path}/material-history`));
  const confirmed = await bounded(read(path));
  const revisions = history?.data;
  const latest = Array.isArray(revisions) && revisions.reduce((result, entry) =>
    !result || entry?.stamp?.number > result.stamp?.number ? entry : result, null);
  if (confirmed?.status !== 200 || confirmed.etag !== reread.etag || confirmed.data?.id !== objectId
    || !matchesFields(confirmed.data) || history?.status !== 200 || latest?.seasonPlanId !== objectId
    || !Number.isSafeInteger(latest.stamp?.number) || latest.stamp.number < 1
    || !matchesFields(latest.material) || !isDeepStrictEqual(normalizeSchedule(latest.material.schedule), schedule)) {
    return fail('Material history did not confirm the written schedule at the completed version.');
  }
  return { ...evidence, ...assessment, materialRevision: latest.stamp.number };
}

// The LocalDateTime JSON and form can differ only by omitted zero seconds.
const period = value => [value?.start, value?.end].map(time => typeof time === 'string'
  ? time.replace(/(T\d\d:\d\d):00(?:\.0+)?$/, '$1') : time);
const normalize = plan => ({ ...plan, timeWindows: plan?.timeWindows?.map(period) });
const normalizeSchedule = schedule => schedule && Object.fromEntries(
  Object.entries(schedule).map(([name, value]) => [name, period(value)]));

// Observe the first-page reads made by React. Do not fetch ahead or substitute responses.
async function taskScreenEvidence(page, read, path, matches) {
  const screen = page.locator('.tasks-workspace');
  await screen.waitFor({ timeout: 10000 });
  const readsDirectory = await screen.locator('.work-filters select').evaluateAll(selects =>
    selects.some(select => select.options[0]?.text === 'Все исполнители'));
  const taskPage = await read(matches);
  const assignments = await Promise.all(taskPage.items.map(task => read(`/api/tasks/${task.id}/assignments`)));
  if (!readsDirectory) return { names: assignments.map(() => null) };
  const root = path.slice(0, -'/tasks/page'.length);
  const [directory] = await Promise.all([
    read('/api/work-participants?limit=20&offset=0'),
    read(`${root}/required-work`),
    // Both the workspace navigation and task permissions load plan detail.
    read(root, 2)
  ]);
  const ids = [...new Set(assignments.flat().map(assignment => assignment.fairyId))];
  const people = new Map(await Promise.all(ids.map(async id => {
    const person = await read(`/api/work-participants/${encodeURIComponent(id)}`);
    if (person?.id !== id || !person.displayName?.trim()) throw new Error('Invalid participant details');
    return [id, person.displayName];
  })));
  return { directory, names: assignments.map(items => items.map(item => people.get(item.fairyId))) };
}

async function readIdentity(row, responses, planReads, control) {
  const data = await Promise.all(responses.map(response => response.json()));
  const actualPlan = row === 'card' ? data[0]?.id : row === 'dashboard' ? data[0]?.season?.id : data[0]?.items?.[0]?.seasonPlanId;
  const itemKey = row.startsWith('tasks') ? 'tasks' : row.startsWith('incidents') ? 'incidents' : null;
  const ids = data[0]?.items?.map(item => item.id);
  const matchesItems = items => Array.isArray(items)
    && items.every(item => isId(item?.id) && item.seasonPlanId === control.planId)
    && new Set(items.map(item => item.id)).size === items.length;
  const matchesPage = page => matchesItems(page?.items) && page.items.length === control[itemKey].length;
  const matchesDashboardPage = page => typeof page?.hasMore === 'boolean' && matchesItems(page.items);
  const matchesDashboard = dashboard => isId(dashboard?.season?.id) && dashboard.season.id === control.planId
    && matchesDashboardPage(dashboard.activeIncidents) && matchesDashboardPage(dashboard.overdueTasks)
    && Array.isArray(dashboard.latestMetrics) && matchesItems(dashboard.latestMetrics.map(item => item?.metric));
  const plans = await Promise.all(planReads.map(response => response.json()));
  const valid = plans.every(plan => plan?.id === control.planId) && data.every(result => itemKey ? matchesPage(result)
    : row === 'dashboard' ? matchesDashboard(result) : result?.id === control.planId);
  return { objectId: actualPlan ?? null, ...(ids && { itemIds: ids }), ...(valid ? { outcome: 'PASS' }
    : { outcome: 'FAIL', reason: 'Unexpected plan or list item identity' }) };
}

export async function runAttempt(page, control, row, actionId, editId, read = path => smokeRead(page, path)) {
  const territory = `PR02-${actionId}`;
  const missing = reason => ({ actionId, outcome: 'BLOCKED', reason });
  if (row === 'edit' && !isId(editId)) return missing('No independent editable draft');
  let start;
  let source;
  try {
    start = await prepare(page, control, row, territory, editId);
    await start.target.waitFor({ state: 'visible', timeout: 10000 });
    if (!await start.target.isEnabled()) return missing('Action not enabled');
    source = new URL(page.url());
    await start.target.evaluate(armTimer, { control, row, territory, path: start.path });
  } catch { return missing('Missing source screen, control data or action'); }
  const observed = new Set();
  const failures = [];
  const responses = [];
  const track = request => {
    const url = new URL(request.url());
    if (url.origin === source.origin && url.pathname.startsWith('/api/')) observed.add(request);
  };
  const collect = response => { if (observed.has(response.request())) responses.push(response); };
  const failed = request => { if (observed.has(request)) failures.push(request); };
  const matches = response => {
    const url = new URL(response.url());
    return url.origin === source.origin && url.pathname === start.path
      && (!start.path.endsWith('/page') || (url.searchParams.get('offset') === '0'
        && url.searchParams.get('limit') === '20' && url.searchParams.size === 2))
      && response.request().method() === (start.method ?? 'GET');
  };
  page.on('request', track);
  page.on('response', collect);
  page.on('requestfailed', failed);
  let event;
  let write;
  try {
    const pending = start.method && page.waitForResponse(matches, { timeout: 10000 }).catch(() => null);
    try {
      await start.target.click({ timeout: 10000 });
      if (row === 'dashboard') {
        // The dashboard disclosure is closed by design. Count this click in the same interval.
        await page.locator('.plan-list-item').filter({ has: page.locator(`a[href="/season-plans/${control.planId}"]`) })
          .locator('.summary-toggle').click({ timeout: 10000 }).catch(() => {});
      }
      const timed = page.evaluate(() => window.pr02);
      if (row === 'tasks-screen') {
        const readObserved = async (key, count = 1) => {
          const predicate = typeof key === 'function' ? key : response => {
            const url = new URL(response.url());
            return url.origin === source.origin && url.pathname + url.search === key
              && response.request().method() === 'GET';
          };
          const observedResponse = response => observed.has(response.request()) && predicate(response);
          const matching = () => responses.filter(observedResponse);
          if (matching().length < count) {
            await page.waitForResponse(response => observedResponse(response) && matching().length >= count, { timeout: 10000 });
          }
          const reads = matching();
          if (reads.some(response => response.status() !== 200)) throw new Error('Failed task screen read');
          const [data] = await Promise.all(reads.map(response => response.json()));
          return data;
        };
        // Forward read evidence to the document, which still checks the rendered controls and owns the clock.
        void Promise.race([taskScreenEvidence(page, readObserved, start.path, matches), timed.then(() => null)])
          .then(evidence => evidence && page.evaluate(value => window.pr02TaskEvidence?.(value), evidence))
          .catch(() => {});
      }
      event = await timed;
    } catch { /* Keep request evidence even if the click or document failed. */ }
    if (pending) write = await pending;
  } finally {
    page.off('request', track);
    page.off('response', collect);
    page.off('requestfailed', failed);
  }
  const diagnostic = (request, status = null) => {
    const { responseEnd } = request.timing();
    return { method: request.method(), path: new URL(request.url()).pathname,
      status, httpMs: responseEnd >= 0 ? responseEnd : null };
  };
  const requests = [...responses.map(response => diagnostic(response.request(), response.status())),
    ...failures.map(request => diagnostic(request))];
  const matching = responses.filter(matches);
  const result = { actionId, objectId: null, source: source.pathname, requests,
    ms: event?.ms ?? null, completedMs: event?.completedMs ?? null };
  if (start.method) {
    try { Object.assign(result, await verifyWrite(page, write, event, territory, editId, read)); }
    catch { Object.assign(result, { outcome: 'FAIL', reason: 'Invalid write response or reread' }); }
  }
  const fail = reason => ({ ...result, outcome: 'FAIL', reason });
  if (requests.some(r => r.status === null || r.status >= 400)) return fail('HTTP error');
  if (!event?.success) return fail('10 s timeout, failed action or incorrect UI data');
  if (start.method) {
    if (matching.length > 1) return fail('Duplicate write');
    return result;
  }
  if (!matching.some(response => response.status() === 200) || !Number.isFinite(event.completedMs)) {
    return { ...result, outcome: 'BLOCKED', reason: 'No fresh measured 200 response from the action' };
  }
  const planReads = responses.filter(response => response.status() === 200 &&
    new URL(response.url()).pathname === `/api/season-plans/${control.planId}`);
  try { return { ...result, ...await readIdentity(row, matching.filter(response => response.status() === 200), planReads, control) }; }
  catch { return fail('Invalid measured read response'); }
}
