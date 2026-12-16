import { useCallback, useState } from 'react';
import { useParams } from 'react-router-dom';
import { actorId, hasRole, isUuid, operationsApi, PAGE_SIZE } from './operationsApi.js';
import { useOperationCommand, useOperationRead } from './useOperations.js';
import { CommandFeedback, OperationError, Pagination, SelectField } from './OperationControls.jsx';
import ResponseForms from './ResponseForms.jsx';

function IncidentList({ incidents }) {
  return <>{incidents.length === 0 && <p>Инцидентов по фильтру нет.</p>}{incidents.map(incident => <article key={incident.id}>
    <h3>{incident.type} — {incident.severity} — {incident.status}</h3>
    <dl><dt>Идентификатор</dt><dd>{incident.id}</dd><dt>Причина</dt><dd>{incident.cause}</dd>
      <dt>Последствия</dt><dd>{incident.consequences}</dd><dt>Зарегистрировал</dt><dd>{incident.openedBy}</dd>
      <dt>Открыт</dt><dd>{incident.openedAt}</dd></dl>
  </article>)}</>;
}
function CorrectionList({ corrections }) {
  return <>{corrections.length === 0 && <p>Коррекций по фильтру нет.</p>}{corrections.map(action => <article key={action.id}>
    <h3>{action.description}</h3>
    <dl><dt>Идентификатор коррекции</dt><dd>{action.id}</dd><dt>Инцидент</dt><dd>{action.incidentId ?? 'Без инцидента'}</dd>
      <dt>Ответственный</dt><dd>{action.owner}</dd><dt>Срок</dt><dd>{action.deadline}</dd><dt>Статус</dt><dd>{action.status}</dd>
      <dt>Ключ дедупликации</dt><dd>{action.deduplicationKey}</dd>
      {action.cancellationReason && <><dt>Сохранённое основание перехода</dt><dd>{action.cancellationReason}</dd></>}
    </dl>
  </article>)}</>;
}
function ResponseHistory({ items }) {
  return <>{items.length === 0 && <p>История пуста.</p>}{items.map(change => <article key={change.command.operationId}>
    <h3>{change.command.kind}</h3>
    <dl><dt>Операция</dt><dd>{change.command.operationId}</dd><dt>Пользователь</dt><dd>{change.actorId}</dd>
      <dt>Время</dt><dd>{change.recordedAt}</dd><dt>Версия политики</dt><dd>{change.policyVersion}</dd>
      {change.command.reason && <><dt>Основание</dt><dd>{change.command.reason}</dd></>}
    </dl>
    <details><summary>Команда и сохранённый результат</summary><pre>{JSON.stringify({ command: change.command, incident: change.incident, correction: change.correction }, null, 2)}</pre></details>
  </article>)}</>;
}

function IncidentsContent({ id, currentActor }) {
  const [draft, setDraft] = useState({ severity: '', status: '' });
  const [filters, setFilters] = useState(draft);
  const [incidentOffset, setIncidentOffset] = useState(0);
  const [historyIncident, setHistoryIncident] = useState('');
  const [historyOffset, setHistoryOffset] = useState(0);
  const [correctionStatus, setCorrectionStatus] = useState('');
  const [formError, setFormError] = useState(null);
  const incidentsLoader = useCallback(() => operationsApi.incidents(id, { ...filters, limit: PAGE_SIZE, offset: incidentOffset }), [id, filters, incidentOffset]);
  const historyLoader = useCallback(() => operationsApi.history(id, { incidentId: historyIncident, limit: PAGE_SIZE, offset: historyOffset }), [id, historyIncident, historyOffset]);
  const correctionsLoader = useCallback(() => operationsApi.corrections(id), [id]);
  // The filtered/paged incident list cannot prove that the entire plan has no open CRITICAL incident.
  const criticalLoader = useCallback(async () => {
    const pages = await Promise.all(['OPEN', 'IN_PROGRESS'].map(status => operationsApi.incidents(id, { severity: 'CRITICAL', status, limit: 1, offset: 0 })));
    return pages.some(page => page.items.length > 0);
  }, [id]);
  const incidents = useOperationRead(incidentsLoader);
  const history = useOperationRead(historyLoader);
  const corrections = useOperationRead(correctionsLoader);
  const critical = useOperationRead(criticalLoader);
  function refresh() { incidents.refresh(); history.refresh(); corrections.refresh(); critical.refresh(); }
  const command = useOperationCommand(currentActor, id, 'response', body => operationsApi.respond(id, body), refresh);
  const incidentItems = incidents.data?.items ?? [];
  const correctionItems = corrections.data ?? [];
  const canManage = hasRole(currentActor, 'CHIEF_GUARDIAN', 'MAGIC_ANOMALY_CONTROLLER', 'CLIMATE_BALANCER');
  const pendingKind = command.pending?.body.kind;
  const canShowCommand = pendingKind === 'CLASSIFY' ? hasRole(currentActor, 'CHIEF_GUARDIAN')
    : pendingKind === 'PROGRESS' ? canManage || (hasRole(currentActor, 'TALENT_COORDINATOR', 'FAIRY_PARTICIPANT')
      && correctionItems.some(action => action.id === command.pending.body.actionId && action.owner === actorId(currentActor)))
      : canManage;
  const loading = incidents.loading || history.loading || corrections.loading || critical.loading;

  return <section aria-labelledby="incidents-title">
    <h1 id="incidents-title">Инциденты и коррекции</h1>
    <aside aria-label="Критическое операционное условие">
      <h2>{critical.error || critical.data == null ? 'Критическое операционное условие: нет данных'
        : critical.data ? 'Критическое операционное условие активно' : 'Критическое операционное условие отсутствует'}</h2>
      <p>Статус сезона не изменяется. Открытый CRITICAL (OPEN/IN_PROGRESS) блокирует готовность, старт/повтор и активацию ритуала, завершение, утверждение отчёта и архивирование. Чтение, задачи, метрики и обработка инцидентов доступны.</p>
      <OperationError error={critical.error} />
    </aside>
    <button type="button" disabled={loading} onClick={refresh}>Обновить операционные данные</button>
    {loading && <p role="status">Загрузка операционных данных…</p>}
    <OperationError error={formError} />
    <section aria-label="Инциденты"><h2>Инциденты</h2>
      <form aria-label="Фильтр инцидентов" onSubmit={event => { event.preventDefault(); setFilters({ ...draft }); setIncidentOffset(0); }}>
        <SelectField label="Тяжесть фильтра" value={draft.severity} onChange={value => setDraft({ ...draft, severity: value })}><option value="">Любая</option>{['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'].map(value => <option key={value}>{value}</option>)}</SelectField>
        <SelectField label="Статус фильтра" value={draft.status} onChange={value => setDraft({ ...draft, status: value })}><option value="">Любой</option>{['OPEN', 'IN_PROGRESS', 'RESOLVED', 'CLOSED'].map(value => <option key={value}>{value}</option>)}</SelectField>
        <button type="submit">Применить фильтр инцидентов</button>
      </form>
      <OperationError error={incidents.error} />
      {incidents.error && incidents.data && <p>Показана последняя полученная страница инцидентов.</p>}
      {incidents.data && <IncidentList incidents={incidentItems} />}
      <Pagination offset={incidentOffset} hasMore={incidents.data?.hasMore} loading={incidents.loading} onChange={setIncidentOffset} suffix=" инцидентов" />
    </section>
    <section aria-label="Коррекции"><h2>Коррекции</h2>
      <OperationError error={corrections.error} />
      {corrections.error && corrections.data && <p>Показан последний полученный список коррекций.</p>}
      <SelectField label="Статус коррекций" value={correctionStatus} onChange={setCorrectionStatus}><option value="">Все статусы</option>{['OPEN', 'IN_PROGRESS', 'DONE', 'CANCELLED'].map(value => <option key={value}>{value}</option>)}</SelectField>
      {corrections.data && <CorrectionList corrections={correctionItems.filter(item => !correctionStatus || item.status === correctionStatus)} />}
    </section>
    <section aria-label="История обработки"><h2>История обработки</h2>
      <SelectField label="Инцидент в истории" value={historyIncident} onChange={value => { setHistoryIncident(value); setHistoryOffset(0); }}>
        <option value="">Все инциденты и коррекции плана</option>
        {historyIncident && !incidentItems.some(item => item.id === historyIncident) && <option value={historyIncident}>{historyIncident}</option>}
        {incidentItems.map(item => <option key={item.id} value={item.id}>{item.cause} ({item.id})</option>)}
      </SelectField>
      <OperationError error={history.error} />
      {history.error && history.data && <p>Показана последняя полученная страница истории.</p>}
      {history.data && <ResponseHistory items={history.data.items} />}
      <Pagination offset={historyOffset} hasMore={history.data?.hasMore} loading={history.loading} onChange={setHistoryOffset} suffix=" истории" />
    </section>
    {canShowCommand && <CommandFeedback command={command} />}
    <p>Ввод срока — в местном часовом поясе браузера. Все команды проверяет сервер; пользователь берётся из сессии.</p>
    <ResponseForms currentActor={currentActor} incidents={incidentItems} corrections={correctionItems} correctionsLoaded={Boolean(corrections.data) && !corrections.error && !corrections.loading} command={command} onError={setFormError} />
  </section>;
}

export default function IncidentsPage({ currentActor = null, id: providedId }) {
  const params = useParams();
  const id = providedId ?? params.id;
  if (!isUuid(id)) return <OperationError error={new Error('Идентификатор плана должен быть UUID.')} />;
  return <IncidentsContent key={`${id}:${actorId(currentActor) ?? ''}`} id={id} currentActor={currentActor} />;
}
