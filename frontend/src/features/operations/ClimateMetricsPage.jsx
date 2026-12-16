import { useCallback, useState } from 'react';
import { useParams } from 'react-router-dom';
import { actorId, hasRole, isUuid, METRIC_REFRESH_MS, metricName, operationsApi, PAGE_SIZE, parseImport, toInstant } from './operationsApi.js';
import { useOperationCommand, useOperationRead } from './useOperations.js';
import { CommandFeedback, OperationError, Pagination, SelectField, TextField } from './OperationControls.jsx';

const emptyFilters = { metric: '', territory: '', from: '', to: '' };
const emptyObservation = { territory: '', source: '', sourceVersion: '', metric: '', value: '', observedAt: '' };

function MeasurementHistory({ items }) {
  return <>{items.length === 0 && <p>Наблюдений по фильтру нет.</p>}
    {items.map(({ metric, assessment, evidence }) => <article key={metric.id}>
      <h3>{metricName(metric.definition)}</h3>
      <dl>
        <dt>Идентификатор</dt><dd>{metric.id}</dd>
        <dt>Значение</dt><dd>{metric.value}</dd><dt>Единица</dt><dd>{metric.unit}</dd>
        <dt>Цель</dt><dd>{metric.target ?? 'Не сохранена'}</dd><dt>Допуск</dt><dd>{metric.tolerance ?? 'Не сохранён'}</dd>
        <dt>Источник</dt><dd>{metric.source}</dd><dt>Событие источника</dt><dd>{metric.sourceEventId}</dd>
        <dt>Время наблюдения</dt><dd>{metric.observedAt}</dd>
      </dl>
      {assessment ? <dl>
        <dt>Сохранённая оценка отклонения</dt><dd>{assessment.score}</dd>
        <dt>Отклонение</dt><dd>{assessment.deviating ? 'Да' : 'Нет'}</dd>
        <dt>Критическое отклонение</dt><dd>{assessment.critical ? 'Да' : 'Нет'}</dd>
      </dl> : <p>Оценка не сохранена</p>}
      {evidence ? <details open><summary>Свидетельство регистрации</summary><dl>
        <dt>Территория</dt><dd>{evidence.observation.territory}</dd>
        <dt>Версия источника</dt><dd>{evidence.observation.sourceVersion}</dd>
        <dt>Получено</dt><dd>{evidence.receivedAt}</dd>
        <dt>Пользователь</dt><dd>{evidence.actorId}</dd>
        <dt>Ревизия целей</dt><dd>{evidence.targetRevision}</dd>
        <dt>Версия правила</dt><dd>{evidence.ruleVersion}</dd>
        <dt>Версия политики</dt><dd>{evidence.policyVersion}</dd>
      </dl></details> : <p>Происхождение не сохранено</p>}
    </article>)}
  </>;
}

function MetricsContent({ id, currentActor }) {
  const [filters, setFilters] = useState(emptyFilters);
  const [draft, setDraft] = useState(emptyFilters);
  const [offset, setOffset] = useState(0);
  const [observation, setObservation] = useState(emptyObservation);
  const [importText, setImportText] = useState('');
  const [formError, setFormError] = useState(null);
  const catalogueLoader = useCallback(() => operationsApi.catalogue(), []);
  const catalogue = useOperationRead(catalogueLoader);
  const historyLoader = useCallback(() => operationsApi.measurements(id, { ...filters, limit: PAGE_SIZE, offset }), [id, filters, offset]);
  const history = useOperationRead(historyLoader, true, METRIC_REFRESH_MS);
  const manual = useOperationCommand(currentActor, id, 'measurement', body => operationsApi.record(id, body), history.refresh);
  const importing = useOperationCommand(currentActor, id, 'import', body => operationsApi.importMetrics(id, body), history.refresh);
  const metrics = catalogue.data ?? [];
  const selectedMetric = metrics.find(metric => metric.key === observation.metric) ?? metrics[0];
  const canRecord = hasRole(currentActor, 'CLIMATE_BALANCER');
  const busy = manual.busy || importing.busy;
  const updateObservation = (key, value) => setObservation(current => ({ ...current, [key]: value }));

  function filterHistory(event) {
    event.preventDefault(); setFormError(null);
    try {
      const from = draft.from ? toInstant(draft.from) : '';
      const to = draft.to ? toInstant(draft.to) : '';
      if (from && to && from >= to) throw new Error('Начало интервала должно быть раньше конца.');
      setFilters({ ...draft, territory: draft.territory.trim(), from, to }); setOffset(0);
    } catch (error) { setFormError(error); }
  }
  async function record(event) {
    event.preventDefault(); setFormError(null);
    try {
      if (!selectedMetric || observation.value.trim() === '' || !Number.isFinite(Number(observation.value))) {
        throw new Error('Укажите метрику и числовое значение.');
      }
      await manual.run({ territory: observation.territory.trim(), source: observation.source.trim(), sourceVersion: observation.sourceVersion.trim(), metric: selectedMetric.key, unit: selectedMetric.unit, value: Number(observation.value), observedAt: toInstant(observation.observedAt) });
    } catch (error) { setFormError(error); }
  }
  async function importObservations(event) {
    event.preventDefault(); setFormError(null);
    try { await importing.run(parseImport(importText, metrics)); } catch (error) { setFormError(error); }
  }

  return <section aria-labelledby="climate-title">
    <h1 id="climate-title">Климатические метрики</h1>
    <p>Фактические наблюдения, не прогноз. Цели, допуски, оценки и свидетельства показаны только из сохранённых данных сервера.</p>
    <p>Автоматическое обновление представления каждую минуту. Оно не запускает импорт источника. Ввод времени — в местном часовом поясе браузера.</p>
    <OperationError error={formError} /><OperationError error={catalogue.error} />
    <section aria-label="Каталог метрик"><h2>Каталог метрик</h2>
      <ul>{metrics.map(metric => <li key={metric.key}>{metricName(metric.key)} — {metric.key} / {metric.unit}</li>)}</ul>
    </section>
    <form aria-label="Фильтр метрик" onSubmit={filterHistory}>
      <SelectField label="Метрика фильтра" value={draft.metric} onChange={value => setDraft({ ...draft, metric: value })}>
        <option value="">Все метрики</option>{metrics.map(metric => <option key={metric.key} value={metric.key}>{metricName(metric.key)}</option>)}
      </SelectField>
      <TextField label="Территория фильтра" value={draft.territory} required={false} maxLength={160} onChange={value => setDraft({ ...draft, territory: value })} />
      <TextField label="От" type="datetime-local" value={draft.from} required={false} onChange={value => setDraft({ ...draft, from: value })} />
      <TextField label="До" type="datetime-local" value={draft.to} required={false} onChange={value => setDraft({ ...draft, to: value })} />
      <button type="submit">Применить фильтр</button>
    </form>
    <section aria-label="История метрик"><h2>История наблюдений</h2>
      <button type="button" onClick={history.refresh} disabled={history.loading}>Обновить метрики</button>
      <OperationError error={history.error} />
      {history.error && history.data && <p>Показана последняя полученная страница. Обновление не подтверждено.</p>}
      {history.loading && <p role="status">Загрузка метрик…</p>}
      {history.data && <MeasurementHistory items={history.data.items} />}
      <Pagination offset={offset} hasMore={history.data?.hasMore} loading={history.loading} onChange={setOffset} />
    </section>
    {canRecord ? <>
      <h2>Ручная регистрация</h2><CommandFeedback command={manual} />
      <form aria-label="Ручное наблюдение" onSubmit={record}><fieldset disabled={busy || !selectedMetric || Boolean(manual.pending)}>
        <TextField label="Территория наблюдения" value={observation.territory} onChange={value => updateObservation('territory', value)} />
        <TextField label="Источник наблюдения" value={observation.source} onChange={value => updateObservation('source', value)} />
        <TextField label="Версия источника" value={observation.sourceVersion} onChange={value => updateObservation('sourceVersion', value)} />
        <SelectField label="Метрика наблюдения" value={selectedMetric?.key ?? ''} onChange={value => updateObservation('metric', value)}>{metrics.map(metric => <option key={metric.key} value={metric.key}>{metricName(metric.key)} ({metric.unit})</option>)}</SelectField>
        <TextField label="Значение" type="number" step="any" value={observation.value} onChange={value => updateObservation('value', value)} />
        <TextField label="Время наблюдения" type="datetime-local" value={observation.observedAt} onChange={value => updateObservation('observedAt', value)} />
        <button type="submit">Сохранить наблюдение</button>
      </fieldset></form>
      <h2>Импорт наблюдений источника</h2><CommandFeedback command={importing} />
      <p>Доступ: Балансировщик климата. Сервер проверяет права и политику. Сохраните исходные source, eventId и sourceVersion для повтора без дублей.</p>
      <form aria-label="Импорт наблюдений" onSubmit={importObservations}><fieldset disabled={busy || metrics.length === 0 || Boolean(importing.pending)}>
        <label>Наблюдения источника (JSON)<textarea required value={importText} onChange={event => setImportText(event.target.value)} /></label>
        <p>Массив 1–500 записей: territory, source, eventId, sourceVersion, metric, unit, value, observedAt (ISO 8601 с часовым поясом).</p>
        <button type="submit">Импортировать</button>
      </fieldset></form>
    </> : <p>Ручной ввод и импорт доступны только Балансировщику климата из текущей сессии.</p>}
  </section>;
}

export default function ClimateMetricsPage({ currentActor = null, id: providedId }) {
  const params = useParams();
  const id = providedId ?? params.id;
  if (!isUuid(id)) return <OperationError error={new Error('Идентификатор плана должен быть UUID.')} />;
  return <MetricsContent key={`${id}:${actorId(currentActor) ?? ''}`} id={id} currentActor={currentActor} />;
}
