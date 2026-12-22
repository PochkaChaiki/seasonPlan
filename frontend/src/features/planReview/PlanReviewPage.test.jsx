import '@testing-library/jest-dom/vitest';
import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import PlanReviewPage from './PlanReviewPage.jsx';

const plan = {
  id: 'plan-1',
  seasonType: 'SPRING',
  targetTerritories: ['Northern Forest'],
  timeWindows: [{ start: '2027-03-01T09:00:00', end: '2027-03-05T18:00:00' }],
  targetClimateMetrics: { temperature: 12 },
  naturalPhenomenonParameters: { blooming: 'early' },
  status: 'SUBMITTED'
};

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/season-plans/plan-1/review']}>
      <Routes>
        <Route path="/season-plans/:id/review" element={<PlanReviewPage currentActor={{ id: 'chief', roles: ['CHIEF_GUARDIAN'] }} />} />
      </Routes>
    </MemoryRouter>
  );
}

function renderPageAs(actor) {
  return render(
    <MemoryRouter initialEntries={['/season-plans/plan-1/review']}>
      <Routes>
        <Route path="/season-plans/:id/review" element={<PlanReviewPage currentActor={actor} />} />
      </Routes>
    </MemoryRouter>
  );
}

describe('PlanReviewPage', () => {
  afterEach(() => cleanup());

  beforeEach(() => {
    sessionStorage.clear();
    vi.restoreAllMocks();
  });

  it('loads and displays plan details and readiness', async () => {
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json(plan))
      .mockResolvedValueOnce(Response.json({ ready: false, errors: { pollenReservation: ['confirmed pollen reservation is required'] } }))
      .mockResolvedValueOnce(Response.json([]));

    renderPage();

    expect(await screen.findByText('Northern Forest')).toBeInTheDocument();
    expect(screen.getByText('Подтвердите резерв пыльцы.')).toBeInTheDocument();
    expect(screen.getByText(/История пуста/i)).toBeInTheDocument();
  });

  it('explains blocked decisions and validates individual condition fields before adding', async () => {
    const user = userEvent.setup();
    const fetch = vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json({ ...plan, status: 'VERIFIED' }))
      .mockResolvedValueOnce(Response.json({ ready: false, errors: {} }))
      .mockResolvedValueOnce(Response.json([]));
    renderPage();
    const returnButton = await screen.findByRole('button', { name: 'Вернуть на доработку' });
    expect(returnButton).toBeDisabled();
    expect(returnButton).toHaveAccessibleDescription('Укажите, что нужно исправить.');
    await user.click(screen.getByRole('button', { name: 'Добавить условие' }));
    expect(screen.getByLabelText('Название условия')).toHaveAccessibleDescription('Введите название условия.');
    expect(screen.getByLabelText('Требуемое подтверждение')).toHaveAccessibleDescription('Укажите, чем подтвердить условие.');
    await user.type(screen.getByLabelText('Ключ условия'), 'weather');
    await user.type(screen.getByLabelText('Название условия'), 'Погода');
    await user.type(screen.getByLabelText('Требуемое подтверждение'), 'Запись');
    await user.click(screen.getByRole('button', { name: 'Добавить условие' }));
    await user.type(screen.getByLabelText('Ключ условия'), ' weather ');
    const approve = screen.getByRole('button', { name: 'Утвердить план' });
    expect(approve).toBeDisabled();
    expect(approve).toHaveAccessibleDescription('Добавьте условие или очистите его поля.');
    await user.click(screen.getByRole('button', { name: 'Добавить условие' }));
    expect(screen.getByLabelText('Ключ условия')).toHaveAccessibleDescription('Это обозначение уже используется.');
    expect(fetch.mock.calls.every(([, options]) => options.method === 'GET')).toBe(true);
    expect(screen.getByText('01.03.2027, 09:00 — 05.03.2027, 18:00')).toBeInTheDocument();
  });

  it('puts the available primary decision before blocked actions', async () => {
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json({ ...plan, status: 'VERIFIED' }))
      .mockResolvedValueOnce(Response.json({ ready: false, errors: {} }))
      .mockResolvedValueOnce(Response.json([]));
    renderPage();
    const approve = await screen.findByRole('button', { name: 'Утвердить план' });
    const verify = screen.getByRole('button', { name: 'Проверить план' });
    expect(approve).toBeEnabled();
    expect(verify).toBeDisabled();
    expect(verify).toHaveAccessibleDescription('План уже проверен.');
    expect(approve.compareDocumentPosition(verify) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('keeps the return reason and audit time without reservation and operation identifiers', async () => {
    const reservation = '11111111-1111-4111-8111-111111111111';
    const operation = '22222222-2222-4222-8222-222222222222';
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json({ ...plan, status: 'DRAFT' }))
      .mockResolvedValueOnce(Response.json({ ready: false, errors: {} }))
      .mockResolvedValueOnce(Response.json([{
        action: 'SEASON_PLAN_RETURNED', actorId: 'chief', createdAt: '2027-03-01T10:01:02Z',
        comment: `Запаса пыльцы недостаточно. [reservation=${reservation}; operation=${operation}]`
      }]));
    renderPage();
    expect(await screen.findByText('Запаса пыльцы недостаточно.')).toBeInTheDocument();
    expect(screen.getByText('01.03.2027, 10:01:02 (UTC)')).toBeInTheDocument();
    expect(screen.queryByText(new RegExp(`${reservation}|${operation}`))).not.toBeInTheDocument();
  });

  it('does not expose operational audit diagnostics in decision history', async () => {
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json(plan))
      .mockResolvedValueOnce(Response.json({ ready: false, errors: {} }))
      .mockResolvedValueOnce(Response.json([
        { action: 'SEASON_PLAN_SUBMITTED', createdAt: '2027-03-01T10:01:02Z' },
        { action: 'SEASON_CALENDAR_RENEWED', createdAt: '2027-03-01T10:01:03Z', comment: 'approval=technical previous=receipt policy=debug' }
      ]));
    renderPage();
    expect(await screen.findByText('План отправлен на согласование')).toBeInTheDocument();
    expect(screen.queryByText(/approval=technical|policy=debug/)).not.toBeInTheDocument();
  });

  it('requires verification before approval and verifies a submitted plan', async () => {
    const user = userEvent.setup();
    const fetchMock = vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json(plan))
      .mockResolvedValueOnce(Response.json({ ready: false, errors: {} }))
      .mockResolvedValueOnce(Response.json([]))
      .mockResolvedValueOnce(Response.json({ ...plan, status: 'VERIFIED' }))
      .mockResolvedValueOnce(Response.json([]));
    renderPage();
    expect(await screen.findByRole('button', { name: 'Утвердить план' })).toBeDisabled();
    await user.click(screen.getByRole('button', { name: 'Проверить план' }));
    expect(await screen.findByText('Проверен', { selector: '.pill', exact: true })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Утвердить план' })).toBeEnabled();
    expect(fetchMock.mock.calls[3][0]).toContain('/season-plans/plan-1/verify');
  });

  it('shows review history and submits a typed approval condition', async () => {
    const user = userEvent.setup();
    const fetchMock = vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json({ ...plan, status: 'VERIFIED' }))
      .mockResolvedValueOnce(Response.json({ ready: false, errors: {} }))
      .mockResolvedValueOnce(Response.json([{ action: 'SEASON_PLAN_VERIFIED', actorId: 'chief', createdAt: '2026-01-01T00:00:00Z', comment: null }]))
      .mockResolvedValueOnce(Response.json({ ...plan, status: 'APPROVED' }))
      .mockResolvedValueOnce(Response.json([]));
    renderPage();
    expect(await screen.findByText('План проверен')).toBeInTheDocument();
    await user.type(screen.getByLabelText('Ключ условия'), 'weather-evidence');
    expect(screen.getByRole('button', { name: 'Утвердить план' })).toBeDisabled();
    await user.type(screen.getByLabelText('Название условия'), 'Weather evidence');
    await user.type(screen.getByLabelText('Требуемое подтверждение'), 'Calibration record');
    await user.selectOptions(screen.getByLabelText('Роль владельца'), 'TALENT_COORDINATOR');
    await user.click(screen.getByRole('button', { name: 'Добавить условие' }));
    await user.click(screen.getByRole('button', { name: 'Утвердить план' }));
    await screen.findByText(/План утверждён/i);
    const payload = JSON.parse(fetchMock.mock.calls[3][1].body);
    expect(payload.conditions).toEqual([{ key: 'weather-evidence', displayText: 'Weather evidence', evidenceRequirement: 'Calibration record', ownerRole: 'TALENT_COORDINATOR' }]);
  });

  it('offers only condition owners who can submit approved-phase evidence and sends their enum values', async () => {
    const user = userEvent.setup();
    const fetchMock = vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json({ ...plan, status: 'VERIFIED', createdBy: 'planner-1' }))
      .mockResolvedValueOnce(Response.json({ ready: false, errors: {} }))
      .mockResolvedValueOnce(Response.json([]))
      .mockResolvedValueOnce(Response.json({ ...plan, status: 'APPROVED' }))
      .mockResolvedValueOnce(Response.json([]))
      .mockResolvedValueOnce(Response.json({ ready: false, errors: {} }));
    renderPage();
    const owner = await screen.findByLabelText('Роль владельца');
    const allowedRoles = ['TALENT_COORDINATOR', 'POLLEN_GUARDIAN', 'CHIEF_GUARDIAN', 'FAIRY_PLANNER'];
    expect(Array.from(owner.options, (option) => option.value)).toEqual(allowedRoles);
    expect(Array.from(owner.options, (option) => option.text)).toEqual(['Координатор талантов', 'Хранитель пыльцы', 'Главный хранитель', 'Автор плана']);
    expect(screen.queryByText(/CLIMATE_BALANCER|FAIRY_PLANNER/)).not.toBeInTheDocument();
    for (const role of allowedRoles) {
      await user.type(screen.getByLabelText('Ключ условия'), role.toLowerCase());
      await user.type(screen.getByLabelText('Название условия'), `Proof ${role}`);
      await user.type(screen.getByLabelText('Требуемое подтверждение'), 'Record');
      await user.selectOptions(owner, role);
      await user.click(screen.getByRole('button', { name: 'Добавить условие' }));
    }
    await user.click(screen.getByRole('button', { name: 'Утвердить план' }));
    await screen.findByText(/План утверждён/);
    expect(JSON.parse(fetchMock.mock.calls[3][1].body).conditions.map((condition) => condition.ownerRole)).toEqual(allowedRoles);
  });

  it('keeps persisted inaccessible condition owners and their server readiness blocker visible', async () => {
    const legacyConditions = [
      { key: 'legacy-climate', displayText: 'Climate proof', evidenceRequirement: 'Calibration', ownerRole: 'CLIMATE_BALANCER' },
      { key: 'legacy-anomaly', displayText: 'Anomaly proof', evidenceRequirement: 'Inspection', ownerRole: 'MAGIC_ANOMALY_CONTROLLER' },
      { key: 'legacy-participant', displayText: 'Participant proof', evidenceRequirement: 'Protocol', ownerRole: 'FAIRY_PARTICIPANT' }
    ];
    const fetchMock = vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json({ ...plan, status: 'APPROVED', approvalConditions: legacyConditions }))
      .mockResolvedValueOnce(Response.json({ ready: false, errors: { approvalConditions: ['Legacy condition evidence is not verified'] } }))
      .mockResolvedValueOnce(Response.json([]));
    renderPage();
    expect(await screen.findByText('Climate proof — Calibration (Балансировщик климата)')).toBeInTheDocument();
    expect(screen.getByText('Anomaly proof — Inspection (Контролёр аномалий)')).toBeInTheDocument();
    expect(screen.getByText('Participant proof — Protocol (Участник)')).toBeInTheDocument();
    expect(screen.queryByText(/legacy-climate:|CLIMATE_BALANCER/)).not.toBeInTheDocument();
    expect(screen.getByText('Проверьте подтверждения условий утверждения.')).toBeInTheDocument();
    expect(screen.queryByText(/Готовность: да/)).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Утвердить план' })).toBeDisabled();
    expect(fetchMock.mock.calls.every(([, options]) => options.method === 'GET')).toBe(true);
  });

  it('refreshes readiness after conditional approval', async () => {
    const user = userEvent.setup();
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json({ ...plan, status: 'VERIFIED' }))
      .mockResolvedValueOnce(Response.json({ ready: true, errors: {} }))
      .mockResolvedValueOnce(Response.json([]))
      .mockResolvedValueOnce(Response.json({ ...plan, status: 'APPROVED', approvalConditions: [{ key: 'weather', displayText: 'Weather', evidenceRequirement: 'proof', ownerRole: 'TALENT_COORDINATOR' }] }))
      .mockResolvedValueOnce(Response.json([]))
      .mockResolvedValueOnce(Response.json({ ready: false, errors: { weather: ['approval condition evidence is not verified'] } }));
    renderPage();
    expect(await screen.findByText(/Готовность: да/i)).toBeInTheDocument();
    await user.type(screen.getByLabelText('Ключ условия'), 'weather');
    await user.type(screen.getByLabelText('Название условия'), 'Weather');
    await user.type(screen.getByLabelText('Требуемое подтверждение'), 'proof');
    await user.click(screen.getByRole('button', { name: 'Добавить условие' }));
    await user.click(screen.getByRole('button', { name: 'Утвердить план' }));
    expect(await screen.findByText('Подтвердите условие «Weather».')).toBeInTheDocument();
    expect(screen.queryByText(/Готовность: да/i)).not.toBeInTheDocument();
  });

  it('does not retain a ready indication if readiness refresh fails', async () => {
    const user = userEvent.setup();
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json({ ...plan, status: 'VERIFIED' }))
      .mockResolvedValueOnce(Response.json({ ready: true, errors: {} }))
      .mockResolvedValueOnce(Response.json([]))
      .mockResolvedValueOnce(Response.json({ ...plan, status: 'APPROVED' }))
      .mockResolvedValueOnce(Response.json([]))
      .mockResolvedValueOnce(Response.json({ message: 'readiness unavailable' }, { status: 503 }));
    renderPage();
    expect(await screen.findByText(/Готовность: да/i)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Утвердить план' }));
    expect(await screen.findByText(/Не удалось обновить готовность/i)).toBeInTheDocument();
    expect(screen.queryByText(/Готовность: да/i)).not.toBeInTheDocument();
    expect(screen.getByText(/План утверждён/i)).toBeInTheDocument();
  });

  it('approves with a comment and displays APPROVED status', async () => {
    const user = userEvent.setup();
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json({ ...plan, status: 'VERIFIED' }))
      .mockResolvedValueOnce(Response.json({ ready: true, errors: {} }))
      .mockResolvedValueOnce(Response.json([]))
      .mockResolvedValueOnce(Response.json({ ...plan, status: 'APPROVED', approvalComment: 'approved for launch' }))
      .mockResolvedValueOnce(Response.json([]));

    renderPage();
    await user.type(await screen.findByLabelText(/Комментарий к решению/i), 'approved for launch');
    await user.click(screen.getByRole('button', { name: 'Утвердить план' }));

    expect(await screen.findByText('Утверждён', { selector: '.pill', exact: true })).toBeInTheDocument();
    expect(screen.getByText('approved for launch')).toBeInTheDocument();
  });

  it('reports motivated return when approval encounters a rejected reservation', async () => {
    const user = userEvent.setup();
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json({ ...plan, status: 'VERIFIED' }))
      .mockResolvedValueOnce(Response.json({ ready: false, errors: {} }))
      .mockResolvedValueOnce(Response.json([]))
      .mockResolvedValueOnce(Response.json({ ...plan, status: 'DRAFT', approvalComment: 'Pollen reservation rejected: stock' }))
      .mockResolvedValueOnce(Response.json([]));
    renderPage();
    await user.click(await screen.findByRole('button', { name: 'Утвердить план' }));
    expect(await screen.findByText(/План возвращён на доработку/i)).toBeInTheDocument();
    expect(screen.getByText(/Pollen reservation rejected: stock/)).toBeInTheDocument();
  });

  it('returns with a comment and displays DRAFT status', async () => {
    const user = userEvent.setup();
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json(plan))
      .mockResolvedValueOnce(Response.json({ ready: false, errors: {} }))
      .mockResolvedValueOnce(Response.json([]))
      .mockResolvedValueOnce(Response.json({ ...plan, status: 'DRAFT', approvalComment: 'revise windows' }))
      .mockResolvedValueOnce(Response.json([]));

    renderPage();
    await user.type(await screen.findByLabelText(/Комментарий к решению/i), 'revise windows');
    await user.click(screen.getByRole('button', { name: 'Вернуть на доработку' }));

    expect(await screen.findByText(/План возвращён на доработку/i)).toBeInTheDocument();
    expect(screen.getByText('Черновик', { selector: '.pill', exact: true })).toBeInTheDocument();
  });

  it('shows backend approval blocking errors', async () => {
    const user = userEvent.setup();
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json({ ...plan, status: 'VERIFIED' }))
      .mockResolvedValueOnce(Response.json({ ready: false, errors: {} }))
      .mockResolvedValueOnce(Response.json([]))
      .mockResolvedValueOnce(
        Response.json(
          { message: 'validation failed', errors: { pollenReservation: ['rejected pollen reservation blocks approval'] } },
          { status: 400 }
        )
      );

    renderPage();
    await user.click(await screen.findByRole('button', { name: 'Утвердить план' }));

    expect(await screen.findByText('Для утверждения нужен подтверждённый резерв пыльцы по текущей версии плана.')).toBeInTheDocument();
  });

  it('keeps a readable draft visible but disables guardian decisions until it is submitted', async () => {
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json({ ...plan, status: 'DRAFT' }))
      .mockResolvedValueOnce(Response.json({ ready: false, errors: {} }))
      .mockResolvedValueOnce(Response.json([]));

    renderPageAs({ role: 'CHIEF_GUARDIAN', id: 'guardian-1' });

    expect(await screen.findByText('Northern Forest')).toBeInTheDocument();
    expect(screen.getByText(/планировщик должен отправить план на согласование/i)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Утвердить план' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Вернуть на доработку' })).toBeDisabled();
  });

  it('shows review history to the planner who created the plan', async () => {
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json({ ...plan, createdBy: 'planner-1' }))
      .mockResolvedValueOnce(Response.json({ ready: false, errors: {} }))
      .mockResolvedValueOnce(Response.json([{ id: 'audit-1', action: 'SEASON_PLAN_SUBMITTED', actorId: 'planner-1', createdAt: '2026-01-01T00:00:00Z' }]));
    renderPageAs({ role: 'FAIRY_PLANNER', id: 'planner-1' });
    expect(await screen.findByText('План отправлен на согласование')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Утвердить план' })).not.toBeInTheDocument();
  });

  it('keeps details and decisions visible when readiness is unavailable and shows the failure', async () => {
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json(plan))
      .mockResolvedValueOnce(Response.json({ message: 'readiness offline' }, { status: 503 }))
      .mockResolvedValueOnce(Response.json([]));
    renderPage();
    expect(await screen.findByText('Northern Forest')).toBeInTheDocument();
    expect(screen.getByText(/Не удалось загрузить готовность к запуску/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Проверить план' })).toBeEnabled();
  });

  it('keeps details visible when audit history fails instead of treating history as empty', async () => {
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json(plan))
      .mockResolvedValueOnce(Response.json({ ready: false, errors: {} }))
      .mockResolvedValueOnce(Response.json({ message: 'audit offline' }, { status: 503 }));
    renderPage();
    expect(await screen.findByText('Northern Forest')).toBeInTheDocument();
    expect(screen.getByText(/Не удалось загрузить историю аудита/)).toBeInTheDocument();
    expect(screen.queryByText(/История пуста/)).not.toBeInTheDocument();
  });

  it('separates missing categories, invalid categories, and tasks that must be ready before launch', async () => {
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json(plan))
      .mockResolvedValueOnce(Response.json({ ready: false, errors: {
        'category:WEATHER': ['missing'], 'task-category:task-1': ['invalid'], 'task:task-2': ['not ready']
      } }))
      .mockResolvedValueOnce(Response.json([]));
    renderPage();
    expect(await screen.findByText('Нет задачи в категории «Погода».')).toBeVisible();
    expect(screen.getByText('Укажите подходящую категорию у каждой задачи.')).toBeVisible();
    expect(screen.getByText('Переведите подготовленные задачи в статус «Готово».')).toBeVisible();
    expect(screen.queryByText('Завершите обязательные задачи.')).not.toBeInTheDocument();
  });

  it('does not present ready false with no blocker details as ready', async () => {
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json(plan))
      .mockResolvedValueOnce(Response.json({ ready: false, errors: {} }))
      .mockResolvedValueOnce(Response.json([]));
    renderPage();
    await screen.findByText('Northern Forest');
    expect(screen.queryByText(/Готовность: да/)).not.toBeInTheDocument();
    expect(screen.getByText(/Готовность: нет/)).toBeInTheDocument();
  });

  it('shows detail load errors for a planner instead of leaving an empty screen', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(Response.json({ message: 'plan forbidden' }, { status: 403 }));
    renderPageAs({ id: 'planner', roles: ['FAIRY_PLANNER'] });
    expect(await screen.findByText('У вас нет прав на это действие.')).toBeInTheDocument();
  });

  it('requires a current guardian actor and supports a provided server id', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(Response.json(plan));
    render(<MemoryRouter><PlanReviewPage id="plan-1" /></MemoryRouter>);
    expect(screen.queryByRole('button', { name: 'Проверить план' })).not.toBeInTheDocument();
    expect(fetch).not.toHaveBeenCalled();
  });

  it('reads a provided server id and clears previous account details on actor change', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json(plan))
      .mockResolvedValueOnce(Response.json({ ready: false, errors: {} }))
      .mockResolvedValueOnce(Response.json([]));
    const view = render(<MemoryRouter><PlanReviewPage id="plan-1" currentActor={{ id: 'chief', roles: ['CHIEF_GUARDIAN'] }} /></MemoryRouter>);
    await screen.findByText('Northern Forest');
    expect(fetch.mock.calls[0][0]).toBe('/api/season-plans/plan-1');
    fetch.mockResolvedValueOnce(Response.json({ message: 'new account forbidden' }, { status: 403 }));
    view.rerender(<MemoryRouter><PlanReviewPage id="plan-1" currentActor={{ id: 'other', roles: ['FAIRY_PLANNER'] }} /></MemoryRouter>);
    expect(screen.queryByText('Northern Forest')).not.toBeInTheDocument();
    expect(await screen.findByText('У вас нет прав на это действие.')).toBeInTheDocument();
  });

  it('hides review summary and decision blocks for non-guardian roles', async () => {
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(Response.json(plan))
      .mockResolvedValueOnce(Response.json({ ready: false, errors: {} }));

    renderPageAs({ role: 'FAIRY_PLANNER', id: 'planner-1' });

    expect((await screen.findAllByText(/Согласование сезонного плана/i)).length).toBeGreaterThan(0);
    expect(screen.queryByText('Northern Forest')).not.toBeInTheDocument();
    expect(screen.queryByText(/Review decisions are available only to CHIEF_GUARDIAN/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/Сводка плана/i)).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'РЈС‚РІРµСЂРґРёС‚СЊ РїР»Р°РЅ' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Р’РµСЂРЅСѓС‚СЊ РЅР° РґРѕСЂР°Р±РѕС‚РєСѓ' })).not.toBeInTheDocument();
  });
});
