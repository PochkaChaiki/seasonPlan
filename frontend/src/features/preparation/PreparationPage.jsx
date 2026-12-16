import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import AppShell from '../../components/AppShell.jsx';
import FieldErrors from '../../components/FieldErrors.jsx';
import { lifecycleApi } from '../../api/lifecycleApi.js';
import { tasksApi } from '../tasks/tasksApi.js';
import RequiredWork from './RequiredWork.jsx';

export default function PreparationPage({ currentActor = null, id: providedId }) {
  const { id: routeId } = useParams();
  const id = providedId ?? routeId;
  const roles = currentActor?.roles ?? (currentActor?.role ? [currentActor.role] : []);
  const coordinator = roles.includes('TALENT_COORDINATOR');
  const canReadPreparation = coordinator || roles.includes('CHIEF_GUARDIAN') || roles.includes('FAIRY_PLANNER');
  const canReadTasks = canReadPreparation || roles.includes('FAIRY_PARTICIPANT');
  const pollen = roles.includes('POLLEN_GUARDIAN') || canReadPreparation;
  return (
    <AppShell title="Подготовка сезона к запуску" activeStep={3} plan={{ id }}>
      <div className="stack">
        <nav className="button-row" aria-label="Разделы подготовки">
          {pollen && <Link to={`/season-plans/${id}/pollen`}>Пыльца и резерв</Link>}
          {canReadTasks && <Link to={`/season-plans/${id}/tasks`}>Задачи и назначения</Link>}
        </nav>
        {id && canReadPreparation ? <PreparationReadiness key={`${id}-${currentActor?.id}-${roles.join(',')}`} id={id} coordinator={coordinator} /> : (
          <p className="note">Откройте доступный раздел подготовки. Готовность подтверждает координатор талантов.</p>
        )}
      </div>
    </AppShell>
  );
}

function PreparationReadiness({ id, coordinator }) {
  const [plan, setPlan] = useState(null);
  const [readiness, setReadiness] = useState(null);
  const [required, setRequired] = useState(null);
  const [errors, setErrors] = useState([]);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');

  useEffect(() => {
    let active = true;
    function failed(error) { if (active) setErrors(previous => [...previous, error]); }
    lifecycleApi.getPlan(id).then(result => { if (active) setPlan(result); }).catch(error => {
      if (error.status !== 403) failed(error);
    });
    lifecycleApi.getReadiness(id).then(result => { if (active) setReadiness(result); }).catch(failed);
    tasksApi.required(id).then(result => { if (active) setRequired(result); }).catch(failed);
    return () => { active = false; };
  }, [id]);

  async function command(action, successMessage) {
    setBusy(true); setErrors([]); setMessage('');
    try {
      const result = await action();
      setPlan(result); setMessage(successMessage);
      setReadiness(null);
      setReadiness(await lifecycleApi.getReadiness(id));
    } catch (error) { setErrors([error]); }
    finally { setBusy(false); }
  }

  return (
    <>
      <RequiredWork items={required} />
      <section className="card stack">
        <h4>Готовность к ритуалу</h4>
        {plan?.status && <p>Статус плана: {plan.status}</p>}
        {readiness === null ? <p>Готовность ещё не загружена.</p> : (
          <>
            <p>{readiness.ready === true ? 'Готовность подтверждена сервером.' : 'Готовность не подтверждена сервером.'}</p>
            <FieldErrors errors={readiness.errors} />
          </>
        )}
        {plan ? (plan.readinessChecklist?.length ? <ul>{plan.readinessChecklist.map(item => (
          <li key={item.key}>
            <span>{item.key}: {item.complete ? 'выполнен' : 'не выполнен'}</span>{' '}
            {coordinator && <button disabled={busy || item.complete} onClick={() => command(
              () => lifecycleApi.completeReadinessChecklistItem(id, item.key), `Пункт ${item.key} выполнен`
            )}>Выполнить {item.key}</button>}
          </li>
        ))}</ul> : <p>Чек-лист пуст. Готовность требует непустой выполненный чек-лист.</p>) : (
          <p>Чек-лист недоступен без права чтения плана. Проверка готовности и раздел задач доступны отдельно.</p>
        )}
        {coordinator && <>
          <button className="primary" disabled={busy || readiness?.ready !== true || (plan && plan.status !== 'APPROVED')} onClick={() => command(
            () => lifecycleApi.markRitualReady(id), 'План переведён в RITUAL_READY'
          )}>Подтвердить готовность</button>
          {readiness?.ready !== true && <p className="note">Переход заблокирован до подтверждения всех условий сервером.</p>}
          <button disabled={busy} onClick={() => { setBusy(true); setErrors([]); setReadiness(null); lifecycleApi.getReadiness(id).then(setReadiness).catch(error => setErrors([error])).finally(() => setBusy(false)); }}>Проверить готовность</button>
        </>}
      </section>
      {message && <p role="status">{message}</p>}
      {errors.map((error, index) => <div key={index} role="alert"><p>{error.message}</p><FieldErrors errors={error.errors} /></div>)}
    </>
  );
}
