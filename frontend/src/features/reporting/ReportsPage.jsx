import { useEffect, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { reportingApi } from './reportingApi.js';
import ReportError from './ReportError.jsx';

const blockerLabels = {
  'ritual-success': 'Нет успешного завершённого ритуала или ритуал ещё идёт.',
  'completed-tasks': 'Не все обязательные задачи завершены.',
  'completed-corrections': 'Не все корректирующие действия завершены.',
  'critical-incidents': 'Есть открытые критические инциденты.',
  'climate-metrics': 'Итоговые климатические метрики неполны.',
  'pollen-totals': 'Нет итоговых данных по пыльце.'
};

function canonicalVersions(history) {
  const versions = new Map();
  for (const report of history) {
    if (!versions.has(report.version) || report.status === 'APPROVED') versions.set(report.version, report);
  }
  return [...versions.values()].sort((a, b) => b.version - a.version);
}

function SnapshotView({ report }) {
  const snapshot = report.snapshot;
  const sources = [
    ['Территории', snapshot.territories], ['Природные явления', snapshot.phenomena],
    ['Целевые метрики', snapshot.targets], ['Задачи и участие', snapshot.tasks],
    ['Метрики и отклонения', snapshot.metrics], ['Инциденты', snapshot.incidents],
    ['Корректирующие действия', snapshot.actions], ['Ритуалы', snapshot.rituals],
    ['Расход пыльцы', snapshot.pollen]
  ];
  return <section className="card" aria-label="Источники отчёта">
    <h2>Сохранённый снимок источников</h2>
    <p>План: {report.seasonPlanId}. Отчёт: {report.id}.</p>
    <p>Тип сезона: {snapshot.seasonType}. Версия каталога: {snapshot.catalogVersion}. Ревизия данных: {snapshot.materialRevision}.</p>
    {sources.map(([label, value]) => <details key={label} open>
      <summary>{label}</summary>
      <pre style={{ overflowX: 'auto' }}>{value == null ? 'Нет данных' : JSON.stringify(value, null, 2)}</pre>
    </details>)}
  </section>;
}

function PolicyResult({ title, result, children }) {
  return <section className="card" aria-label={title}>
    <h2>{title}</h2>
    {!result && <p role="status">Загрузка…</p>}
    {result?.error?.code === 'REPORT_POLICY_UNAVAILABLE'
      ? <p>{title === 'KPI' ? 'KPI недоступны: политика расчёта не утверждена.' : 'Сравнение недоступно: политика сравнения не утверждена.'}</p>
      : result?.error ? <ReportError error={result.error} /> : result && children}
  </section>;
}

export default function ReportsPage({ currentActor = null, id: providedId }) {
  const { id: routeId } = useParams();
  const id = providedId ?? routeId;
  const roles = currentActor?.roles ?? [];
  const actorKey = `${currentActor?.id ?? currentActor?.userId}:${currentActor?.username}:${roles.join(',')}`;
  if (!currentActor) return <main className="page-shell"><p role="alert">Войдите для просмотра отчётов.</p></main>;
  if (!roles.some((role) => ['CHIEF_GUARDIAN', 'FAIRY_PLANNER'].includes(role))) {
    return <main className="page-shell"><p role="alert">Недостаточно прав для просмотра отчётов.</p></main>;
  }
  if (!id) return <main className="page-shell"><p role="alert">Не указан план сезона.</p></main>;
  return <ReportsContent key={`${id}:${actorKey}`} id={id} currentActor={currentActor} />;
}

function ReportsContent({ id, currentActor }) {
  const [plan, setPlan] = useState(null);
  const [versions, setVersions] = useState([]);
  const [nextOffset, setNextOffset] = useState(null);
  const [selectedVersion, setSelectedVersion] = useState('');
  const [report, setReport] = useState(null);
  const [kpis, setKpis] = useState(null);
  const [comparison, setComparison] = useState(null);
  const [title, setTitle] = useState('');
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [reload, setReload] = useState(0);
  const [detailReload, setDetailReload] = useState(0);
  const mounted = useRef(true);
  const chief = currentActor.roles.includes('CHIEF_GUARDIAN');
  const ownsPlan = [currentActor.id, currentActor.userId, currentActor.username].filter(Boolean).includes(plan?.createdBy);
  const mutable = !!plan && ['ACTIVE', 'COMPLETED'].includes(plan.status) && (chief || ownsPlan);
  const latest = versions[0];
  const canApprove = mutable && chief && report?.status === 'DRAFT'
    && report.version === latest?.version && report.blockers.length === 0;
  const canArchive = chief && plan?.status === 'COMPLETED' && latest?.status === 'APPROVED';

  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);

  useEffect(() => {
    let active = true;
    setLoading(true); setError(null); setPlan(null); setReport(null); setVersions([]); setNextOffset(null); setSelectedVersion('');
    Promise.all([reportingApi.getPlan(id), reportingApi.historyPage(id)])
      .then(([nextPlan, page]) => {
        if (!active) return;
        const nextVersions = canonicalVersions(page.items);
        setPlan(nextPlan); setVersions(nextVersions); setNextOffset(page.hasMore ? page.items.length : null);
        setSelectedVersion(nextVersions[0]?.version.toString() ?? '');
      })
      .catch((reason) => { if (active) setError(reason); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [id, reload]);

  useEffect(() => {
    let active = true;
    setReport(null); setKpis(null);
    if (selectedVersion) {
      reportingApi.version(id, selectedVersion)
        .then((value) => { if (active) setReport(value); })
        .catch((reason) => { if (active) setError(reason); });
      reportingApi.kpis(id, selectedVersion)
        .then((value) => { if (active) setKpis({ value }); })
        .catch((reason) => { if (active) setKpis({ error: reason }); });
    }
    return () => { active = false; };
  }, [id, selectedVersion, detailReload]);

  useEffect(() => {
    let active = true;
    setComparison(null);
    reportingApi.comparison(id)
      .then((value) => { if (active) setComparison({ value }); })
      .catch((reason) => { if (active) setComparison({ error: reason }); });
    return () => { active = false; };
  }, [id, reload, detailReload]);

  async function loadOlder() {
    if (busy || nextOffset === null) return;
    setBusy(true); setError(null);
    try {
      const page = await reportingApi.historyPage(id, nextOffset);
      if (!mounted.current) return;
      setVersions((current) => canonicalVersions([...current, ...page.items]));
      setNextOffset(page.hasMore ? nextOffset + page.items.length : null);
    } catch (reason) { if (mounted.current) setError(reason); }
    finally { if (mounted.current) setBusy(false); }
  }

  async function runCommand(command, archive = false) {
    setBusy(true); setError(null);
    let accepted = false;
    try {
      const result = await command();
      if (!mounted.current) return;
      accepted = true;
      if (archive) setPlan(result);
      else { setReport(result); setPlan(null); }
      // Approval returns a report, not plan state. Read the resulting state; never infer COMPLETED.
      const [nextPlan, page] = await Promise.all([reportingApi.getPlan(id), reportingApi.historyPage(id)]);
      if (!mounted.current) return;
      const nextVersions = canonicalVersions(page.items);
      setPlan(nextPlan); setVersions(nextVersions); setNextOffset(page.hasMore ? page.items.length : null);
      const resultInPage = !archive && nextVersions.some((entry) => entry.version === result.version);
      setSelectedVersion(resultInPage ? String(result.version) : nextVersions[0]?.version.toString() ?? '');
      setDetailReload((value) => value + 1);
    } catch (reason) {
      if (mounted.current) {
        if (!reason?.status) setPlan(null);
        setError(accepted
          ? { message: 'Команда принята. Не удалось обновить состояние. Повторите загрузку перед следующей операцией.' }
          : !reason?.status
            ? { message: 'Результат команды неизвестен. Проверьте соединение и повторите загрузку перед следующей операцией.' }
            : reason);
      }
    } finally { if (mounted.current) setBusy(false); }
  }

  async function download(format) {
    setBusy(true); setError(null);
    try { await reportingApi.download(id, report.version, format); }
    catch (reason) { if (mounted.current) setError(reason); }
    finally { if (mounted.current) setBusy(false); }
  }

  return <main className="page-shell">
    <header className="site-header"><div><h1>Итоговые отчёты сезона</h1><p>План: {id}</p></div>
      <Link to={`/season-plans/${encodeURIComponent(id)}/audit-log`}>Журнал аудита сезона</Link>
    </header>
    {plan && <p>Состояние плана: {plan.status}</p>}
    {loading && <p role="status">Загрузка отчётов…</p>}
    <ReportError error={error} />
    {error && <button type="button" disabled={busy || loading} onClick={() => setReload((value) => value + 1)}>Повторить загрузку</button>}
    {!loading && plan && <section className="card">
      <h2>Версии отчёта</h2>
      {versions.length ? <label className="field">Версия отчёта
        <select value={selectedVersion} disabled={busy} onChange={(event) => { setError(null); setSelectedVersion(event.target.value); }}>
          {versions.map((value) => <option key={value.version} value={value.version}>Версия {value.version} — {value.status} — {value.title}</option>)}
        </select>
      </label> : <p>Отчётов пока нет.</p>}
      {nextOffset !== null && <button type="button" disabled={busy} onClick={loadOlder}>Загрузить предыдущие версии</button>}
      {selectedVersion && !report && <p role="status">Загрузка версии…</p>}
    </section>}
    {report && <>
      <section className="card">
        <h2>{report.title}</h2>
        <p>Версия: {report.version}</p><p>Состояние отчёта: {report.status}</p>
        <p>Создан: {report.createdAt}. Автор: {report.createdBy}.</p>
        {report.status === 'APPROVED' && <p>Утвердил: {report.approvedBy}. Дата: {report.approvedAt}.</p>}
        <p>Сохранённая версия доступна только для чтения. Изменение представления создаёт новую версию, не меняет этот снимок и не обновляет источники.</p>
        <h3>Причины блокировки утверждения</h3>
        {report.blockers.length ? <ul>{report.blockers.map((blocker) => <li key={blocker}>{blockerLabels[blocker] ?? blocker}</li>)}</ul>
          : <p>В снимке нет причин блокировки. Актуальность источников и возможность утверждения проверяет сервер.</p>}
        {chief && report.status === 'DRAFT' && plan?.status !== 'ARCHIVED' && <button type="button" disabled={busy || !canApprove}
          onClick={() => runCommand(() => reportingApi.approve(id, report.id))}>Утвердить отчёт и завершить сезон</button>}
        {report.status === 'APPROVED' && <div className="button-row">
          <button type="button" disabled={busy} onClick={() => download('HTML')}>Скачать HTML</button>
          <button type="button" disabled={busy} onClick={() => download('PDF')}>Скачать PDF</button>
        </div>}
      </section>
      <SnapshotView report={report} />
      <PolicyResult title="KPI" result={kpis}>
        {kpis?.value && <><p>Только значения сервера. Версия политики: {report.kpiEvidence?.policyVersion ?? 'не указана'}.</p>
          <pre style={{ overflowX: 'auto' }}>{JSON.stringify(kpis.value, null, 2)}</pre></>}
      </PolicyResult>
    </>}
    {mutable && <section className="card"><h2>Новая версия отчёта</h2>
      <form onSubmit={(event) => { event.preventDefault(); if (title.trim()) runCommand(() => reportingApi.generate(id, title.trim())); }}>
        <label className="field">Название новой версии<input required value={title} disabled={busy} onChange={(event) => setTitle(event.target.value)} /></label>
        <div className="button-row">
          <button type="submit" disabled={busy || !title.trim()}>Сформировать новую версию</button>
          <button type="button" disabled={busy || !title.trim() || !report}
            onClick={() => runCommand(() => reportingApi.present(id, report.id, title.trim()))}>Создать версию представления</button>
        </div>
      </form>
    </section>}
    {canArchive && <section className="card"><h2>Архивирование</h2>
      <p>Отдельная команда после завершения сезона. Архив доступен только для чтения.</p>
      <button type="button" disabled={busy} onClick={() => runCommand(() => reportingApi.archive(id), true)}>Архивировать сезон</button>
    </section>}
    {plan && <PolicyResult title="Сравнение сезонов" result={comparison}>
      {comparison?.value && (comparison.value.length ? <ul>{comparison.value.map((value) => <li key={`${value.seasonPlanId}:${value.id}`}>
        {value.title} — план {value.seasonPlanId}, версия {value.version}, {value.status}, каталог {value.snapshot.catalogVersion}, утверждён {value.approvedAt}
      </li>)}</ul> : <p>Сервер не выбрал сезоны для сравнения.</p>)}
    </PolicyResult>}
    {busy && <p role="status">Выполнение операции…</p>}
  </main>;
}
