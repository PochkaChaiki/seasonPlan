import '@testing-library/jest-dom/vitest';
import { cleanup, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { DateTimeField, DateTimePeriod } from './DateTimeField.jsx';

afterEach(cleanup);

function Field({ initial = '', onChange = () => {}, onSubmit = () => {}, ...props }) {
  const [value, setValue] = useState(initial);
  return <form onSubmit={event => { event.preventDefault(); onSubmit(value); }}>
    <DateTimeField label="Наблюдение" value={value} onChange={next => { setValue(next); onChange(next); }} {...props} />
    <button>Сохранить</button>
  </form>;
}

function Period({ initial, onSubmit = () => {}, ...props }) {
  const [value, setValue] = useState(initial);
  return <form onSubmit={event => { event.preventDefault(); onSubmit(value); }}>
    <DateTimePeriod label="Период" value={value} onChange={setValue} {...props} />
    <button>Сохранить</button>
  </form>;
}

const openCalendar = label => screen.getByRole('button', { name: `Календарь: ${label}` });
const day = label => within(screen.getByRole('dialog')).getByRole('button', { name: label });
const dayCell = label => day(label).closest('[role="gridcell"]');

describe('DateTimeField', () => {
  it('keeps invalid edits visible, prevents stale submission and then saves the corrected value', async () => {
    const user = userEvent.setup();
    const onSubmit = vi.fn();
    const onChange = vi.fn();
    render(<Field required initial="2027-03-01T10:30:42.123456" onSubmit={onSubmit} onChange={onChange} />);
    const date = screen.getByRole('textbox', { name: 'Дата' });
    expect(date).toHaveValue('01.03.2027');
    expect(screen.getByRole('textbox', { name: 'Время' })).toHaveValue('10:30');
    await user.click(screen.getByRole('button', { name: 'Сохранить' }));
    expect(onSubmit).toHaveBeenLastCalledWith('2027-03-01T10:30:42.123456');
    onSubmit.mockClear();
    await user.clear(date);
    await user.type(date, '31.04.2027');
    await user.click(screen.getByRole('button', { name: 'Сохранить' }));
    expect(date).toHaveAccessibleDescription(expect.stringMatching(/ДД\.ММ\.ГГГГ/));
    expect(date).toBeInvalid();
    expect(date).toHaveValue('31.04.2027');
    expect(onChange).not.toHaveBeenCalled();
    expect(onSubmit).not.toHaveBeenCalled();
    await user.clear(date);
    await user.type(date, '30.04.2027');
    await user.click(screen.getByRole('button', { name: 'Сохранить' }));
    expect(onSubmit).toHaveBeenLastCalledWith('2027-04-30T10:30:42.123456');
  });

  it('does not invent a time when selecting a calendar day for an empty date-time', async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    render(<Field onChange={onChange} />);
    await user.click(openCalendar('Наблюдение'));
    await user.keyboard('{Enter}');
    expect(screen.getByRole('textbox', { name: 'Дата' })).not.toHaveValue('');
    expect(screen.getByRole('textbox', { name: 'Время' })).toHaveValue('');
    expect(screen.getByRole('textbox', { name: 'Время' })).toBeInvalid();
    expect(onChange).not.toHaveBeenCalled();
    expect(openCalendar('Наблюдение')).toHaveFocus();
  });

  it('supports month and week navigation, selection and Escape focus return', async () => {
    const user = userEvent.setup();
    render(<Field kind="date" initial="2028-01-31" />);
    await user.tab();
    await user.tab();
    expect(openCalendar('Наблюдение')).toHaveFocus();
    await user.keyboard('{Enter}');
    expect(day('31 января 2028 г.')).toHaveFocus();
    await user.keyboard('{PageDown}');
    expect(day('29 февраля 2028 г.')).toHaveFocus();
    await user.keyboard('{ArrowRight}');
    expect(day('1 марта 2028 г.')).toHaveFocus();
    await user.keyboard('{Home}');
    expect(day('28 февраля 2028 г.')).toHaveFocus();
    await user.keyboard('{Escape}');
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(openCalendar('Наблюдение')).toHaveFocus();
    await user.keyboard('{Enter}{ArrowRight}{Enter}');
    expect(screen.getByRole('textbox', { name: 'Дата' })).toHaveValue('01.02.2028');
    expect(openCalendar('Наблюдение')).toHaveFocus();
  });

  it('uses a replacement controlled value after an incomplete edit', async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    const { rerender } = render(<DateTimeField label="Наблюдение" value="2028-01-31T12:23" onChange={onChange} />);
    const time = screen.getByRole('textbox', { name: 'Время' });
    await user.clear(time);
    await user.type(time, '1');
    rerender(<DateTimeField label="Наблюдение" value="2029-01-31T08:13" onChange={onChange} />);
    expect(time).toHaveValue('08:13');
    expect(time).toBeValid();
    expect(onChange).not.toHaveBeenCalled();
  });
});

describe('DateTimePeriod', () => {
  it('shows both endpoints and every intervening day across months and edits the selected endpoint', async () => {
    const user = userEvent.setup();
    const onSubmit = vi.fn();
    render(<Period kind="date" initial={{ start: '2027-03-30', end: '2027-04-03' }} onSubmit={onSubmit} />);
    await user.click(openCalendar('Период'));
    expect(dayCell('30 марта 2027 г.')).toHaveAttribute('aria-selected', 'true');
    expect(dayCell('31 марта 2027 г.')).toHaveAttribute('aria-selected', 'true');
    expect(dayCell('29 марта 2027 г.')).toHaveAttribute('aria-selected', 'false');
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Следующий месяц' }));
    expect(dayCell('1 апреля 2027 г.')).toHaveAttribute('aria-selected', 'true');
    expect(dayCell('2 апреля 2027 г.')).toHaveAttribute('aria-selected', 'true');
    expect(dayCell('3 апреля 2027 г.')).toHaveAttribute('aria-selected', 'true');
    expect(dayCell('4 апреля 2027 г.')).toHaveAttribute('aria-selected', 'false');
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Конец' }));
    await user.click(day('4 апреля 2027 г.'));
    await user.click(screen.getByRole('button', { name: 'Сохранить' }));
    expect(onSubmit).toHaveBeenCalledWith({ start: '2027-03-30', end: '2027-04-04' });
  });

  it('blocks reversed and equal date-time endpoints but permits optional open ends', async () => {
    const user = userEvent.setup();
    const onSubmit = vi.fn();
    render(<Period initial={{ start: '2027-03-01T10:00', end: '2027-03-01T09:00' }} onSubmit={onSubmit} />);
    const end = within(screen.getByRole('group', { name: 'Конец' }));
    await user.click(screen.getByRole('button', { name: 'Сохранить' }));
    expect(onSubmit).not.toHaveBeenCalled();
    expect(end.getByRole('textbox', { name: 'Дата' })).toHaveAccessibleDescription(expect.stringMatching(/Начало периода/));
    await user.clear(end.getByRole('textbox', { name: 'Время' }));
    await user.type(end.getByRole('textbox', { name: 'Время' }), '10:00');
    await user.click(screen.getByRole('button', { name: 'Сохранить' }));
    expect(onSubmit).not.toHaveBeenCalled();
    await user.clear(end.getByRole('textbox', { name: 'Дата' }));
    await user.clear(end.getByRole('textbox', { name: 'Время' }));
    await user.click(screen.getByRole('button', { name: 'Сохранить' }));
    expect(onSubmit).toHaveBeenCalledWith({ start: '2027-03-01T10:00', end: '' });
  });
});
