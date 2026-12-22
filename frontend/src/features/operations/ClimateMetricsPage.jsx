import { useCallback, useRef, useState } from 'react';
import { useParams } from 'react-router-dom';
import AppShell from '../../components/AppShell.jsx';
import { DateTimeField, DateTimePeriod } from '../../components/dateTime/DateTimeField.jsx';
import { formatDateTime } from '../../components/dateTime/dateTime.js';
import { actorId, hasRole, isUuid, METRIC_REFRESH_MS, metricName, operationsApi, PAGE_SIZE, parseImport, toInstant } from './operationsApi.js';
import { useOperationCommand, useOperationRead } from './useOperations.js';
import { CommandFeedback, OperationEditor, OperationError, Pagination, SelectField, TextField } from './OperationControls.jsx';
import './operations.css';

const emptyFilters = { metric: '', territory: '', from: '', to: '' };
const emptyObservation = { territory: '', source: '', sourceVersion: '', metric: '', value: '', observedAt: '' };
const units = { CELSIUS: '°C', PERCENT: '%', G_PER_M3: 'г/м³', INDEX: 'индекс' };
const unitName = key => units[key] ?? '';

function MeasurementHistory({ items }) {
  if (!items.length) return <p>Наблюдений по фильтру нет.</p>;
  return <div className="ops-records">
    {items.map(({ metric, assessment, evidence }) => <article className="ops-record" key={metric.id}>
      <h3>{metricName(metric.definition)} <span className="ops-muted">·</span> {metric.value} {unitName(metric.unit)}</h3>
      <p className="ops-record-meta">
        <time dateTime={metric.observedAt}>{formatDateTime(metric.observedAt)}</time>
        {evidence?.observation.territory && <strong>{evidence.observation.territory}</strong>}
        {assessment && <span className={`ops-pill${assessment.critical ? ' ops-critical' : ''}`}>
          {assessment.critical ? 'Критическое отклонение' : assessment.deviating ? 'Есть отклонение' : 'В норме'}
        </span>}
      </p>
      <details><summary>Данные наблюдения</summary><dl>
        <div><dt>Цель</dt><dd>{metric.target ?? 'Не сохранена'}</dd></div>
        <div><dt>Допуск</dt><dd>{metric.tolerance ?? 'Не сохранён'}</dd></div>
        <div><dt>Оценка отклонения</dt><dd>{assessment?.score ?? 'Оценка не сохранена'}</dd></div>
        <div><dt>Источник</dt><dd>{metric.source}</dd></div>
        {evidence ? <>
          <div><dt>Версия источника</dt><dd>{evidence.observation.sourceVersion}</dd></div>
          <div><dt>Получено</dt><dd>{formatDateTime(evidence.receivedAt)}</dd></div>
        </> : <div><dt>Происхождение</dt><dd>Происхождение не сохранено</dd></div>}
      </dl></details>
    </article>)}
  </div>;
}

function MetricsContent({ id, currentActor }) {
  const [filters, setFilters] = useState(emptyFilters);
  const [draft, setDraft] = useState({ metric: '', territory: '', period: { start: '', end: '' } });
  const [offset, setOffset] = useState(0);
  const [observation, setObservation] = useState(emptyObservation);
  const [importText, setImportText] = useState('');
  const [formError, setFormError] = useState(null);
  const [filterError, setFilterError] = useState(null);
  const [editor, setEditor] = useState(null);
  const launch = useRef(null);
  const catalogueLoader = useCallback(() => operationsApi.catalogue(), []);
  const catalogue = useOperationRead(catalogueLoader);
  const historyLoader = useCallback(() => operationsApi.measurements(id, { ...filters, limit: PAGE_SIZE, offset }), [id, filters, offset]);
  const history = useOperationRead(historyLoader, true, METRIC_REFRESH_MS);
  const manual = useOperationCommand(currentActor, id, 'measurement', body => operationsApi.record(id, body), history.refresh);
  const importing = useOperationCommand(currentActor, id, 'import', body => operationsApi.importMetrics(id, body), history.refresh);
  const metrics = catalogue.data ?? [];
  const selectedMetric = metrics.find(metric => metric.key === observation.metric) ?? metrics[0];
  const denial = history.denial ?? catalogue.denial;
  const canRecord = hasRole(currentActor, 'CLIMATE_BALANCER') && !denial;
  const busy = manual.busy || importing.busy;
  const updateObservation = (key, value) => setObservation(current => ({ ...current, [key]: value }));
  const filterCount = Object.values(filters).filter(Boolean).length;

  function openEditor(event, next) {
    launch.current = event.currentTarget;
    setFormError(null);
    setEditor(next);
  }
  function closeEditor() {
    setEditor(null);
    launch.current?.focus();
  }
  function filterHistory(event) {
    event.preventDefault(); setFilterError(null);
    try {
      const from = draft.period.start ? toInstant(draft.period.start) : '';
      const to = draft.period.end ? toInstant(draft.period.end) : '';
      if (from && to && from >= to) throw new Error('Начало периода должно быть раньше конца. Проверьте местное время.');
      setFilters({ metric: draft.metric, territory: draft.territory.trim(), from, to }); setOffset(0);
    } catch (error) { setFilterError(error); }
  }
  async function record(event) {
    event.preventDefault(); setFormError(null);
    const form = event.currentTarget;
    if (!canRecord || busy || manual.pending || !selectedMetric || !form.reportValidity()) return;
    try {
      if (observation.value.trim() === '' || !Number.isFinite(Number(observation.value))) {
        throw new Error('Значение: введите число.');
      }
      await manual.run({ territory: observation.territory.trim(), source: observation.source.trim(), sourceVersion: observation.sourceVersion.trim(), metric: selectedMetric.key, unit: selectedMetric.unit, value: Number(observation.value), observedAt: toInstant(observation.observedAt) });
    } catch (error) { setFormError(error); }
  }
  async function importObservations(event) {
    event.preventDefault(); setFormError(null);
    if (!canRecord || busy || importing.pending || !metrics.length || !event.currentTarget.reportValidity()) return;
    try { await importing.run(parseImport(importText, metrics)); } catch (error) { setFormError(error); }
  }

  return <AppShell title="Климатические метрики">
    <div className="ops-page">
      <div className="button-row ops-actions">
        {canRecord && <>
          <button type="button" className="primary" aria-expanded={editor === 'manual'} onClick={event => openEditor(event, 'manual')}>Записать наблюдение</button>
          <button type="button" aria-expanded={editor === 'import'} onClick={event => openEditor(event, 'import')}>Импорт наблюдений</button>
        </>}
        <button type="button" onClick={() => { history.refresh(); if (catalogue.error || catalogue.denial) catalogue.refresh(); }}
          disabled={history.loading || catalogue.loading}>Обновить метрики</button>
      </div>
      {denial ? <OperationError error={denial} /> : <>
        <OperationError error={catalogue.error} />
        {canRecord && <>
          {!editor && !selectedMetric && !catalogue.loading && <p className="ops-muted">Список метрик недоступен. Обновите данные, чтобы добавить наблюдение.</p>}
          {editor !== 'manual' && (manual.pending || manual.message || manual.error) && <CommandFeedback command={manual} subject="ручное наблюдение" />}
          {editor !== 'import' && (importing.pending || importing.message || importing.error) && <CommandFeedback command={importing} subject="импорт наблюдений" />}
          {editor === 'manual' && <OperationEditor key="manual" title="Ручное наблюдение" onClose={closeEditor}>
            <CommandFeedback command={manual} subject="ручное наблюдение" />
            <OperationError error={formError} />
            {!selectedMetric && <p>Список метрик недоступен. Обновите данные и попробуйте снова.</p>}
            <form aria-label="Ручное наблюдение" onSubmit={record}>
              <fieldset className="ops-form" disabled={busy || !selectedMetric || Boolean(manual.pending)}>
                <TextField label="Территория наблюдения" value={observation.territory} pattern=".*\S.*" onChange={value => updateObservation('territory', value)} />
                <TextField label="Источник наблюдения" value={observation.source} pattern=".*\S.*" onChange={value => updateObservation('source', value)} />
                <TextField label="Версия источника" value={observation.sourceVersion} pattern=".*\S.*" onChange={value => updateObservation('sourceVersion', value)} />
                <SelectField label="Метрика наблюдения" value={selectedMetric?.key ?? ''} onChange={value => updateObservation('metric', value)}>
                  {metrics.map(metric => <option key={metric.key} value={metric.key}>{metricName(metric.key)} ({unitName(metric.unit)})</option>)}
                </SelectField>
                <TextField label="Значение" type="number" step="any" value={observation.value} onChange={value => updateObservation('value', value)} />
                <div className="ops-form-wide ops-date-range">
                  <DateTimeField label="Время наблюдения" value={observation.observedAt} onChange={value => updateObservation('observedAt', value)} required />
                  <p className="ops-muted">Укажите местное время.</p>
                </div>
                <button className="primary" type="submit">Сохранить наблюдение</button>
              </fieldset>
            </form>
          </OperationEditor>}
          {editor === 'import' && <OperationEditor key="import" title="Импорт наблюдений" onClose={closeEditor}>
            <CommandFeedback command={importing} subject="импорт наблюдений" />
            <OperationError error={formError} />
            {!metrics.length && <p>Для импорта нужен список метрик. Обновите данные.</p>}
            <form aria-label="Импорт наблюдений" onSubmit={importObservations}>
              <fieldset className="ops-form" disabled={busy || !metrics.length || Boolean(importing.pending)}>
                <div className="ops-field ops-form-wide">
                  <label htmlFor="ops-import-data">Наблюдения источника (JSON)</label>
                  <textarea id="ops-import-data" required value={importText} onChange={event => setImportText(event.target.value)} aria-describedby="ops-import-help" />
                  <p className="ops-muted" id="ops-import-help">Вставьте от 1 до 500 записей из источника без изменений. Дата и время должны содержать часовой пояс.</p>
                </div>
                <button className="primary" type="submit">Импортировать</button>
              </fieldset>
            </form>
          </OperationEditor>}
        </>}
        <section className="ops-section" aria-labelledby="ops-measurements"><h2 id="ops-measurements">История наблюдений</h2>
          <details className="ops-filters"><summary>Фильтры метрик{filterCount ? ` (${filterCount})` : ''}</summary>
            <form className="ops-form" aria-label="Фильтр метрик" onSubmit={filterHistory}>
              <SelectField label="Метрика фильтра" value={draft.metric} onChange={value => setDraft({ ...draft, metric: value })}>
                <option value="">Все метрики</option>{metrics.map(metric => <option key={metric.key} value={metric.key}>{metricName(metric.key)}</option>)}
              </SelectField>
              <TextField label="Территория фильтра" value={draft.territory} required={false} maxLength={160} onChange={value => setDraft({ ...draft, territory: value })} />
              <div className="ops-form-wide ops-date-range"><DateTimePeriod label="Период (местное время)" value={draft.period} onChange={period => setDraft({ ...draft, period })} /></div>
              <div className="ops-form-wide"><OperationError error={filterError} /></div>
              <button type="submit">Применить фильтр</button>
            </form>
          </details>
          <OperationError error={history.error} />
          {history.error && history.data && <p>Показана последняя полученная страница.</p>}
          {history.loading && !history.data && <p role="status">Загрузка метрик…</p>}
          {history.data && <MeasurementHistory items={history.data.items} />}
          <Pagination offset={offset} hasMore={history.data?.hasMore} loading={history.loading} onChange={setOffset} />
        </section>
      </>}
    </div>
  </AppShell>;
}

export default function ClimateMetricsPage({ currentActor = null, id: providedId }) {
  const params = useParams();
  const id = providedId ?? params.id;
  if (!isUuid(id)) return <AppShell title="Климатические метрики"><OperationError error={new Error('Не удалось открыть сезон. Вернитесь к списку сезонов.')} /></AppShell>;
  return <MetricsContent key={`${id}:${actorId(currentActor) ?? ''}`} id={id} currentActor={currentActor} />;
}
