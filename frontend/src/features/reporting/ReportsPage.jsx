import { useContext, useEffect, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import AppShell from '../../components/AppShell.jsx';
import { PlanWorkspaceContext } from '../../components/PlanWorkspaceContext.js';
import { formatDateTime } from '../../components/dateTime/dateTime.js';
import { reportingApi } from './reportingApi.js';
import ReportError from './ReportError.jsx';
import { ReportComparison, ReportKpis, ReportSnapshot } from './ReportEvidence.jsx';
import { blockerLabel, reportStatusLabel } from './reportLabels.js';
import './reports.css';

function canonicalVersions(history) {
  const versions = new Map();
  for (const report of history) {
    if (!versions.has(report.version) || report.status === 'APPROVED') versions.set(report.version, report);
  }
  return [...versions.values()].sort((a, b) => b.version - a.version);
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
  const workspace = useContext(PlanWorkspaceContext);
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
  const blockers = [...new Set((report?.blockers ?? []).map(blockerLabel))];
  const approvalReasons = !mutable ? [plan ? 'Сначала активируйте сезон.' : 'Обновите состояние сезона.']
    : report?.version !== latest?.version ? ['Выберите последнюю версию отчёта.'] : [];
  const showApproval = chief && report?.status === 'DRAFT' && plan?.status !== 'ARCHIVED';
  const reportWarnings = showApproval ? [...approvalReasons, ...blockers] : blockers;
  const canArchive = chief && plan?.status === 'COMPLETED' && latest?.status === 'APPROVED';

  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);

  useEffect(() => {
    let active = true;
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
    reportingApi.comparison(id)
      .then((value) => { if (active) setComparison({ value }); })
      .catch((reason) => { if (active) setComparison({ error: reason }); });
    return () => { active = false; };
  }, [id, reload, detailReload]);

  function reloadReports() {
    setLoading(true); setError(null); setPlan(null); setReport(null); setVersions([]); setNextOffset(null);
    setSelectedVersion(''); setKpis(null); setComparison(null);
    setReload((value) => value + 1);
  }

  function selectVersion(version) {
    if (version === selectedVersion) return;
    setError(null); setSelectedVersion(version); setReport(null); setKpis(null);
  }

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
      setReport(null); setKpis(null); setComparison(null);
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

  const titleError = error?.errors?.title ? 'Проверьте название отчёта.' : '';
  const titleHint = titleError || (!title.trim() ? 'Введите название новой версии.' : '');
  return <AppShell title="Итоговые отчёты сезона" plan={plan}>
    <div className="reports-workspace">
      {loading && <p role="status">Загрузка отчётов…</p>}
      <ReportError error={error} />
      {error && <button className="report-retry" type="button" disabled={busy || loading}
        onClick={reloadReports}>Повторить загрузку</button>}
      {!workspace && <Link to={`/season-plans/${encodeURIComponent(id)}/audit-log`}>Журнал аудита сезона</Link>}
      {!loading && plan && <div className="report-version-bar">
        {versions.length ? <label className="report-version">Версия отчёта
          <select value={selectedVersion} disabled={busy} onChange={(event) => selectVersion(event.target.value)}>
            {versions.map((value) => <option key={value.version} value={value.version}>
              Версия {value.version} — {reportStatusLabel(value.status)}
            </option>)}
          </select>
        </label> : <p>Отчётов пока нет.</p>}
        {nextOffset !== null && <button type="button" disabled={busy} onClick={loadOlder}>Загрузить предыдущие версии</button>}
        {selectedVersion && !report && !error && <p role="status">Загрузка версии…</p>}
      </div>}
      {(report || canArchive) && <section className="card report-current" aria-label="Выбранная версия и действия">
        {report && <>
          <div className="report-state"><span className={`pill ${report.status === 'APPROVED' ? 'accent' : ''}`}>
            {reportStatusLabel(report.status)}
          </span><span>Версия {report.version}</span></div>
          <h2 className="report-title">{report.title}</h2>
          {reportWarnings.length > 0 && <ul id="report-approval-help" className="report-blockers">
            {reportWarnings.map((reason) => <li key={reason}>{reason}</li>)}
          </ul>}
          {showApproval && <button type="button" className="primary" disabled={busy || reportWarnings.length > 0}
            aria-describedby={reportWarnings.length ? 'report-approval-help' : undefined}
            onClick={() => runCommand(() => reportingApi.approve(id, report.id))}>Утвердить отчёт и завершить сезон</button>}
          {report.status === 'APPROVED' && <div className="button-row">
            <button type="button" className="primary" disabled={busy} onClick={() => download('PDF')}>Скачать PDF</button>
            <button type="button" disabled={busy} onClick={() => download('HTML')}>Скачать HTML</button>
          </div>}
        </>}
        {canArchive && <div className="report-archive">
          <button type="button" disabled={busy} onClick={() => runCommand(() => reportingApi.archive(id), true)}>Архивировать сезон</button>
        </div>}
        {report && <p className="report-meta">
          Создан: <time dateTime={report.createdAt}>{formatDateTime(report.createdAt)}</time>
          {report.approvedAt && <> · Утверждение: <time dateTime={report.approvedAt}>{formatDateTime(report.approvedAt)}</time></>}
        </p>}
      </section>}
      {mutable && <details className="report-disclosure" open={!selectedVersion || undefined}>
        <summary>Новая версия отчёта</summary>
        <form className="report-new-version" onSubmit={(event) => {
          event.preventDefault();
          if (title.trim()) runCommand(() => reportingApi.generate(id, title.trim()));
        }}>
          <label className="field" htmlFor="report-title">Название новой версии</label>
          <input id="report-title" required value={title} disabled={busy} aria-invalid={Boolean(titleError) || undefined}
            aria-describedby={titleHint ? 'report-title-hint' : undefined}
            onChange={(event) => { if (titleError) setError(null); setTitle(event.target.value); }} />
          {titleHint && <p className={titleError ? 'report-validation' : 'report-meta'} id="report-title-hint">{titleHint}</p>}
          <div className="button-row">
            <button type="submit" className="primary" disabled={busy || !title.trim()}>Сформировать новую версию</button>
            {report && <button type="button" disabled={busy || !title.trim()}
              onClick={() => runCommand(() => reportingApi.present(id, report.id, title.trim()))}>Создать версию представления</button>}
          </div>
        </form>
      </details>}
      {busy && <p role="status">Выполнение операции…</p>}
      {report && <>
        <ReportSnapshot key={report.version} snapshot={report.snapshot} />
        <ReportKpis result={kpis} />
      </>}
      {plan && <ReportComparison result={comparison} />}
    </div>
  </AppShell>;
}
