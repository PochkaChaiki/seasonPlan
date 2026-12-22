import { useLayoutEffect, useRef, useState } from 'react';
import { dayFromKey, dayKey, localToday, manualDay, utcDay } from './dateTime.js';

const monthFormat = new Intl.DateTimeFormat('ru-RU', { month: 'long', year: 'numeric', timeZone: 'UTC' });
const fullDate = new Intl.DateTimeFormat('ru-RU', { dateStyle: 'long', timeZone: 'UTC' });
const weekdays = ['Пн', 'Вт', 'Ср', 'Чт', 'Пт', 'Сб', 'Вс'];
const mondayIndex = day => (day.getUTCDay() + 6) % 7;
const inBounds = day => day.getUTCFullYear() >= 1 && day.getUTCFullYear() <= 9999;
const moveDays = (day, distance) => utcDay(day.getUTCFullYear(), day.getUTCMonth(), day.getUTCDate() + distance);

function moveMonths(day, distance) {
  const year = day.getUTCFullYear();
  const month = day.getUTCMonth() + distance;
  const lastDay = utcDay(year, month + 1, 0).getUTCDate();
  return utcDay(year, month, Math.min(lastDay, day.getUTCDate()));
}

function monthWeeks(year, month) {
  const pad = mondayIndex(utcDay(year, month, 1));
  const days = utcDay(year, month + 1, 0).getUTCDate();
  return Array.from({ length: Math.ceil((pad + days) / 7) }, (_, week) =>
    weekdays.map((_, index) => {
      const day = week * 7 + index - pad + 1;
      return day > 0 && day <= days ? utcDay(year, month, day) : null;
    }));
}

export function DateCalendar({ id, initialDay, start, end, selection, startLabel, endLabel, onTarget, onPick, onClose }) {
  const [cursor, setCursor] = useState(initialDay);
  const dayRef = useRef(null);
  const focusDay = useRef(true);
  const cursorDay = dayFromKey(cursor);
  const year = cursorDay.getUTCFullYear();
  const month = cursorDay.getUTCMonth();
  const today = localToday();
  const heading = `${id}-month`;

  useLayoutEffect(() => {
    if (focusDay.current) {
      dayRef.current?.focus();
      focusDay.current = false;
    }
  }, [cursor]);

  function navigate(next, focus = false) {
    if (!inBounds(next)) return;
    const key = dayKey(next);
    if (cursor === key) return;
    focusDay.current = focus;
    setCursor(key);
  }

  function onDayKey(event, day) {
    const keys = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -7, ArrowDown: 7,
      Home: -mondayIndex(day), End: 6 - mondayIndex(day) };
    if (Object.hasOwn(keys, event.key)) {
      event.preventDefault();
      navigate(moveDays(day, keys[event.key]), true);
    } else if (event.key === 'PageUp' || event.key === 'PageDown') {
      event.preventDefault();
      const step = event.key === 'PageUp' ? -1 : 1;
      navigate(moveMonths(day, step * (event.shiftKey ? 12 : 1)), true);
    }
  }

  function chooseTarget(target) {
    onTarget(target);
    const next = target === 'start' ? start : end;
    if (next) navigate(dayFromKey(next));
  }

  const isPeriod = Boolean(endLabel);
  return <section id={id} role="dialog" aria-label="Календарь" className="sp-date-calendar">
    {isPeriod && <div className="sp-date-targets" role="group" aria-label="Выбрать дату для">
      <button type="button" aria-pressed={selection === 'start'} onClick={() => chooseTarget('start')}>{startLabel}</button>
      <button type="button" aria-pressed={selection === 'end'} onClick={() => chooseTarget('end')}>{endLabel}</button>
    </div>}
    <div className="sp-date-calendar-heading">
      <button type="button" aria-label="Предыдущий месяц" aria-disabled={!inBounds(moveMonths(cursorDay, -1))}
        onClick={() => navigate(moveMonths(cursorDay, -1))}>‹</button>
      <strong id={heading} aria-live="polite">{monthFormat.format(cursorDay)}</strong>
      <button type="button" aria-label="Следующий месяц" aria-disabled={!inBounds(moveMonths(cursorDay, 1))}
        onClick={() => navigate(moveMonths(cursorDay, 1))}>›</button>
    </div>
    <div role="grid" aria-labelledby={heading} aria-multiselectable={isPeriod || undefined}>
      <div role="row" className="sp-date-week">
        {weekdays.map(name => <span key={name} role="columnheader">{name}</span>)}
      </div>
      {monthWeeks(year, month).map((week, row) => <div key={row} role="row" className="sp-date-week">
        {week.map((day, column) => {
          if (!day) return <div key={column} role="gridcell" />;
          const key = dayKey(day);
          const isStart = key === start;
          const isEnd = key === end;
          const selected = isStart || isEnd || Boolean(start && end && key > start && key < end);
          const endpoint = isStart && isEnd ? `${startLabel}, ${endLabel}` : isEnd ? endLabel : isStart && isPeriod ? startLabel : undefined;
          return <div key={column} role="gridcell" aria-selected={selected} data-endpoint={isStart || isEnd ? '' : undefined}>
            <button type="button" ref={key === cursor ? dayRef : undefined} tabIndex={key === cursor ? 0 : -1}
              aria-label={fullDate.format(day)} aria-description={endpoint} aria-current={key === today ? 'date' : undefined}
              onKeyDown={event => onDayKey(event, day)} onClick={() => { setCursor(key); onPick(manualDay(key)); }}>
              {day.getUTCDate()}
            </button>
          </div>;
        })}
      </div>)}
    </div>
    <button className="sp-date-done" type="button" onClick={onClose}>Закрыть календарь</button>
  </section>;
}
