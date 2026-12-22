import { useCallback, useRef, useState } from 'react';
import { useParams } from 'react-router-dom';
import AppShell from '../../components/AppShell.jsx';
import { formatDateTime } from '../../components/dateTime/dateTime.js';
import { actorId, hasRole, isUuid, operationsApi, PAGE_SIZE } from './operationsApi.js';
import { isReadDenied, useOperationCommand, useOperationRead } from './useOperations.js';
import { CommandFeedback, OperationError, Pagination, SelectField } from './OperationControls.jsx';
import ResponseForms from './ResponseForms.jsx';
import { correctionStatuses, incidentStatuses, incidentTypes, mutableCorrection, responseKinds, severities } from './responseDisplay.js';
import './operations.css';

const emptyFilters = { severity: '', status: '' };

function Options({ labels, all }) {
  return <><option value="">{all}</option>
    {Object.entries(labels).map(([value, name]) => <option key={value} value={value}>{name}</option>)}
  </>;
}

function IncidentList({ incidents }) {
  if (!incidents.length) return <p>Инцидентов по фильтру нет.</p>;
  return <div className="ops-records">{incidents.map(incident => <article className="ops-record" key={incident.id}>
    <div className="ops-record-meta">
      <span className={`ops-pill${incident.severity === 'CRITICAL' ? ' ops-critical' : ''}`}>{severities[incident.severity] ?? 'Тяжесть не указана'}</span>
      <strong>{incidentTypes[incident.type] ?? 'Инцидент'}</strong>
      <span>{incidentStatuses[incident.status]}</span>
      <time dateTime={incident.openedAt}>{formatDateTime(incident.openedAt)}</time>
    </div>
    <h3>{incident.cause}</h3>
    <p>{incident.consequences}</p>
  </article>)}</div>;
}

function CorrectionList({ corrections, incidentItems, currentActor }) {
  if (!corrections.length) return <p>Коррекций по фильтру нет.</p>;
  return <div className="ops-records">{corrections.map(action => {
    const incident = incidentItems.find(item => item.id === action.incidentId);
    const owner = action.owner === actorId(currentActor) ? 'Вы' : action.owner;
    return <article className="ops-record" key={action.id}>
      <div className="ops-record-meta">
        <span className="ops-pill">{correctionStatuses[action.status] ?? 'Статус не указан'}</span>
        <span>Срок: <time dateTime={action.deadline}>{formatDateTime(action.deadline)}</time></span>
      </div>
      <h3>{action.description}</h3>
      <dl>
        <div><dt>Ответственный</dt><dd>{owner}</dd></div>
        <div><dt>Инцидент</dt><dd>{incident?.cause ?? (action.incidentId ? 'Связанный инцидент вне списка' : 'Без инцидента')}</dd></div>
        {action.cancellationReason && <div><dt>Основание</dt><dd>{action.cancellationReason}</dd></div>}
      </dl>
    </article>;
  })}</div>;
}

function ResponseHistory({ items }) {
  if (!items.length) return <p>История пуста.</p>;
  return <div className="ops-records">{items.map(({ command, incident, correction, recordedAt }) => <article className="ops-record" key={command.operationId}>
    <div className="ops-section-head">
      <h3>{responseKinds[command.kind] ?? 'Изменение'}</h3>
      <time className="ops-muted" dateTime={recordedAt}>{formatDateTime(recordedAt)}</time>
    </div>
    <dl>
      {(incident?.cause || command.cause) && <div><dt>Инцидент</dt><dd>{incident?.cause ?? command.cause}</dd></div>}
      {(incident?.consequences || command.consequences) && <div><dt>Последствия</dt><dd>{incident?.consequences ?? command.consequences}</dd></div>}
      {(correction?.description || command.description) && <div><dt>Коррекция</dt><dd>{correction?.description ?? command.description}</dd></div>}
      {incident?.status && <div><dt>Статус инцидента</dt><dd>{incidentStatuses[incident.status]}</dd></div>}
      {incident?.severity && <div><dt>Тяжесть</dt><dd>{severities[incident.severity]}</dd></div>}
      {correction?.status && <div><dt>Статус коррекции</dt><dd>{correctionStatuses[correction.status]}</dd></div>}
      {command.reason && <div><dt>Основание</dt><dd>{command.reason}</dd></div>}
    </dl>
  </article>)}</div>;
}

function IncidentsContent({ id, currentActor }) {
  const [draft, setDraft] = useState(emptyFilters);
  const [filters, setFilters] = useState(emptyFilters);
  const [incidentOffset, setIncidentOffset] = useState(0);
  const [historyIncident, setHistoryIncident] = useState(null);
  const [historyOffset, setHistoryOffset] = useState(0);
  const [correctionStatus, setCorrectionStatus] = useState('');
  const [editor, setEditor] = useState(null);
  const launch = useRef(null);
  const incidentsLoader = useCallback(() => operationsApi.incidents(id, { ...filters, limit: PAGE_SIZE, offset: incidentOffset }), [id, filters, incidentOffset]);
  const historyLoader = useCallback(() => operationsApi.history(id, { incidentId: historyIncident?.id, limit: PAGE_SIZE, offset: historyOffset }), [id, historyIncident, historyOffset]);
  const correctionsLoader = useCallback(() => operationsApi.corrections(id), [id]);
  // The filtered/paged incident list cannot prove that the entire plan has no open critical incident.
  const criticalLoader = useCallback(async () => {
    const pages = await Promise.allSettled(['OPEN', 'IN_PROGRESS'].map(status => operationsApi.incidents(id, { severity: 'CRITICAL', status, limit: 1, offset: 0 })));
    const errors = pages.filter(page => page.status === 'rejected').map(page => page.reason);
    if (errors.length) throw errors.find(isReadDenied) ?? errors[0];
    return pages.some(page => page.value.items.length > 0);
  }, [id]);
  const incidents = useOperationRead(incidentsLoader);
  const history = useOperationRead(historyLoader);
  const corrections = useOperationRead(correctionsLoader);
  const critical = useOperationRead(criticalLoader);
  function refresh() { incidents.refresh(); history.refresh(); corrections.refresh(); critical.refresh(); }
  const command = useOperationCommand(currentActor, id, 'response', body => operationsApi.respond(id, body), refresh);
  const incidentItems = incidents.data?.items ?? [];
  const correctionItems = corrections.data ?? [];
  const denial = incidents.denial ?? history.denial ?? corrections.denial ?? critical.denial;
  const canManage = hasRole(currentActor, 'CHIEF_GUARDIAN', 'MAGIC_ANOMALY_CONTROLLER', 'CLIMATE_BALANCER');
  const canClassify = hasRole(currentActor, 'CHIEF_GUARDIAN');
  const canProgressOwn = hasRole(currentActor, 'TALENT_COORDINATOR', 'FAIRY_PARTICIPANT');
  const canProgress = correctionItems.some(action => mutableCorrection(action) && (canManage || (canProgressOwn && action.owner === actorId(currentActor))));
  const pendingCommand = command.pending?.body;
  const canShowCommand = pendingCommand?.kind === 'CLASSIFY' ? canClassify
    : pendingCommand?.kind === 'PROGRESS' ? canManage || (canProgressOwn
      && correctionItems.some(action => action.id === pendingCommand.actionId && action.owner === actorId(currentActor))) : (pendingCommand ? canManage : canManage || canProgressOwn);
  const loading = incidents.loading || history.loading || corrections.loading || critical.loading;
  const incidentsLoaded = Boolean(incidents.data) && !incidents.error && !incidents.loading;
  const correctionsLoaded = Boolean(corrections.data) && !corrections.error && !corrections.loading;
  const filterCount = Object.values(filters).filter(Boolean).length;
  const historyOptions = historyIncident && !incidentItems.some(item => item.id === historyIncident.id)
    ? [historyIncident, ...incidentItems] : incidentItems;
  const feedback = canShowCommand && <CommandFeedback command={command} subject={pendingCommand && [responseKinds[pendingCommand.kind], command.pending.subject].filter(Boolean).join(' — ')} />;

  function openEditor(event, next) {
    launch.current = event.currentTarget;
    setEditor(next);
  }
  function closeEditor() {
    setEditor(null);
    launch.current?.focus();
  }

  return <AppShell title="Инциденты и коррекции">
    <div className="ops-page">
      <div className="button-row ops-actions">
        {!denial && canManage && <>
          <button type="button" className="primary" aria-expanded={editor === 'register'} onClick={event => openEditor(event, 'register')}>Новый инцидент</button>
          <button type="button" aria-label="Обработать инцидент" aria-expanded={editor === 'respond'} onClick={event => openEditor(event, 'respond')}>Обработать</button>
          <button type="button" aria-expanded={editor === 'correction'} onClick={event => openEditor(event, 'correction')}>Добавить коррекцию</button>
        </>}
        {!denial && (canProgress || editor === 'progress') && (canManage || canProgressOwn) && <button type="button" aria-label="Обновить статус коррекции" aria-expanded={editor === 'progress'}
          onClick={event => openEditor(event, 'progress')}>Статус коррекции</button>}
        <button type="button" aria-label="Обновить операционные данные" disabled={loading} onClick={refresh}>Обновить</button>
      </div>
      {denial ? <OperationError error={denial} /> : <>
        <aside className={critical.data && !critical.error ? 'ops-critical ops-critical-banner' : 'ops-muted'} aria-label="Критические инциденты">
          <strong>{critical.error || critical.data == null ? 'Нет данных о критических инцидентах'
            : critical.data ? 'Есть критические инциденты' : 'Открытых критических инцидентов нет'}</strong>
          {critical.data && !critical.error && <p>Устраните их, чтобы продолжить сезон.</p>}
          <OperationError error={critical.error} />
        </aside>
        {editor && (editor === 'progress' ? canManage || canProgressOwn : canManage) ?
          <ResponseForms key={editor} {...{ editor, onClose: closeEditor, currentActor, canManage, canClassify,
            incidents: incidentItems, corrections: correctionItems, incidentsLoaded, correctionsLoaded, command, feedback }} /> : feedback}
        <section className="ops-section" aria-labelledby="ops-incidents"><h2 id="ops-incidents">Инциденты</h2>
          <details className="ops-filters"><summary>Фильтры инцидентов{filterCount ? ` (${filterCount})` : ''}</summary>
            <form className="ops-form" aria-label="Фильтр инцидентов" onSubmit={event => { event.preventDefault(); setFilters({ ...draft }); setIncidentOffset(0); }}>
              <SelectField label="Тяжесть фильтра" value={draft.severity} onChange={severity => setDraft({ ...draft, severity })}><Options labels={severities} all="Любая тяжесть" /></SelectField>
              <SelectField label="Статус фильтра" value={draft.status} onChange={status => setDraft({ ...draft, status })}><Options labels={incidentStatuses} all="Любой статус" /></SelectField>
              <button type="submit">Применить фильтр инцидентов</button>
            </form>
          </details>
          <OperationError error={incidents.error} />
          {incidents.error && incidents.data && <p>Показана последняя полученная страница инцидентов.</p>}
          {incidents.loading && !incidents.data && <p role="status">Загрузка инцидентов…</p>}
          {incidents.data && <IncidentList incidents={incidentItems} />}
          <Pagination offset={incidentOffset} hasMore={incidents.data?.hasMore} loading={incidents.loading} onChange={setIncidentOffset} suffix=" инцидентов" />
        </section>
        <section className="ops-section" aria-labelledby="ops-corrections">
          <div className="ops-section-head"><h2 id="ops-corrections">Коррекции</h2>
            <div className="ops-status-filter"><SelectField label="Статус коррекций" value={correctionStatus} onChange={setCorrectionStatus}>
              <Options labels={correctionStatuses} all="Все статусы" />
            </SelectField></div>
          </div>
          <OperationError error={corrections.error} />
          {corrections.error && corrections.data && <p>Показан последний полученный список коррекций.</p>}
          {corrections.loading && !corrections.data && <p role="status">Загрузка коррекций…</p>}
          {corrections.data && <CorrectionList corrections={correctionItems.filter(item => !correctionStatus || item.status === correctionStatus)} {...{ incidentItems, currentActor }} />}
        </section>
        <details className="ops-history"><summary>История обработки</summary>
          <div className="ops-section">
            <div className="ops-status-filter"><SelectField label="Инцидент в истории" value={historyIncident?.id ?? ''}
              onChange={value => { setHistoryIncident(historyOptions.find(item => item.id === value) ?? null); setHistoryOffset(0); }}>
              <option value="">Все изменения</option>
              {historyOptions.map(item => <option key={item.id} value={item.id}>{item.cause}</option>)}
            </SelectField></div>
            {historyIncident && <p className="ops-muted">История инцидента: {historyIncident.cause}</p>}
            <OperationError error={history.error} />
            {history.error && history.data && <p>Показана последняя полученная страница истории.</p>}
            {history.loading && !history.data && <p role="status">Загрузка истории…</p>}
            {history.data && <ResponseHistory items={history.data.items} />}
            <Pagination offset={historyOffset} hasMore={history.data?.hasMore} loading={history.loading} onChange={setHistoryOffset} suffix=" истории" />
          </div>
        </details>
      </>}
    </div>
  </AppShell>;
}

export default function IncidentsPage({ currentActor = null, id: providedId }) {
  const params = useParams();
  const id = providedId ?? params.id;
  if (!isUuid(id)) return <AppShell title="Инциденты и коррекции"><OperationError error={new Error('Не удалось открыть сезон. Вернитесь к списку сезонов.')} /></AppShell>;
  return <IncidentsContent key={`${id}:${actorId(currentActor) ?? ''}`} id={id} currentActor={currentActor} />;
}
