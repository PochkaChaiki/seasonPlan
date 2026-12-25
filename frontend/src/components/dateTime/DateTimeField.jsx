import { useId, useLayoutEffect, useRef, useState } from 'react';
import { DateCalendar } from './DateCalendar.jsx';
import { compareDateTimes, editDateTime, formatOffset, localToday, readDateTime, readManualDay } from './dateTime.js';
import './dateTime.css';

function useDateDraft(value, kind, offset, required, onChange, onDraftChange) {
  const [stored, setStored] = useState(null);
  const source = readDateTime(value, kind);
  const draft = stored?.value === value && stored.kind === kind ? stored : source;
  if (stored && draft === source) setStored(null);
  const validation = editDateTime(draft, { value, kind, offset, required: required || Boolean(value && !source.date) });

  function update(part, text) {
    const next = { ...draft, [part]: text };
    const result = editDateTime(next, { value, kind, offset, required });
    const nextValue = result.error ? value : result.value;
    setStored({ ...next, kind, value: nextValue });
    onDraftChange?.(Boolean(result.error));
    if (nextValue !== value) onChange(nextValue);
  }

  return { ...draft, offset: source.offset || offset, validation, update };
}

function DateInputs({ draft, kind, required, invalid, rangeError }) {
  const id = useId();
  const dateRef = useRef(null);
  const timeRef = useRef(null);
  const [showError, setShowError] = useState(false);
  const error = draft.validation.error ?? rangeError;
  const field = draft.validation.field ?? 'date';
  const visibleError = error && (showError || rangeError);
  const zone = kind === 'instant' ? formatOffset(draft.offset) : '';

  useLayoutEffect(() => {
    dateRef.current?.setCustomValidity(field === 'date' ? error ?? '' : '');
    timeRef.current?.setCustomValidity(field === 'time' ? error ?? '' : '');
  }, [field, error, kind]);

  function input(part, label, pattern, ref) {
    const itemId = `${id}-${part}`;
    const show = visibleError && field === part;
    const describedBy = [`${itemId}-format`, part === 'time' && zone ? `${id}-zone` : '', show ? `${id}-error` : ''].filter(Boolean).join(' ');
    return <div className="sp-date-input">
      <label htmlFor={itemId}>{label}</label>
      <input id={itemId} ref={ref} type="text" placeholder={part === 'date' ? '31.12.2027' : '09:30'} required={required}
        autoComplete="off" spellCheck={false} aria-describedby={describedBy} aria-invalid={Boolean(invalid || show) || undefined}
        value={draft[part]} onChange={event => draft.update(part, event.target.value)}
        onBlur={() => { if (draft.date || draft.time) setShowError(true); }} onInvalid={() => setShowError(true)} />
      <span className="sp-date-hint" id={`${itemId}-format`}>{pattern}</span>
      {part === 'time' && zone && <span className="sp-date-hint" id={`${id}-zone`}>{zone}</span>}
    </div>;
  }

  return <>
    <div className="sp-date-parts">
      {input('date', 'Дата', 'ДД.ММ.ГГГГ', dateRef)}
      {kind !== 'date' && input('time', 'Время', 'ЧЧ:ММ', timeRef)}
    </div>
    {visibleError && <p id={`${id}-error`} className="sp-date-error" role="alert">{error}</p>}
  </>;
}

function DateControl({ label, startLabel, endLabel, start, end, kind, required, disabled, invalid }) {
  const id = useId();
  const trigger = useRef(null);
  const [selection, setSelection] = useState(null);
  const isPeriod = Boolean(end);
  const startDay = readManualDay(start.date);
  const endDay = end ? readManualDay(end.date) : '';
  const startValue = start.validation.value;
  const endValue = end?.validation.value;
  const orderError = startValue && endValue && compareDateTimes(startValue, endValue) >= 0
    ? 'Начало периода должно быть раньше конца.' : undefined;
  const open = Boolean(selection && !disabled);
  if (disabled && selection) setSelection(null);

  function close(restoreFocus = false) {
    if (restoreFocus) trigger.current?.focus();
    setSelection(null);
  }

  function pick(date) {
    if (selection === 'end') end.update('date', date);
    else start.update('date', date);
    if (isPeriod && selection === 'start') setSelection('end');
    else close(true);
  }

  return <fieldset className="sp-date-control" disabled={disabled}
    onBlur={event => { if (open && !event.currentTarget.contains(event.relatedTarget)) close(); }}
    onKeyDown={event => { if (open && event.key === 'Escape') { event.preventDefault(); event.stopPropagation(); close(true); } }}>
    <legend>{label}</legend>
    <div className="sp-date-endpoints">
      <div role={isPeriod ? 'group' : undefined} aria-labelledby={isPeriod ? `${id}-start` : undefined}>
        {isPeriod && <div className="sp-date-endpoint-title" id={`${id}-start`}>{startLabel}</div>}
        <DateInputs {...{ draft: start, kind, required, invalid }} />
      </div>
      {end && <div role="group" aria-labelledby={`${id}-end`}>
        <div className="sp-date-endpoint-title" id={`${id}-end`}>{endLabel}</div>
        <DateInputs {...{ draft: end, kind, required, invalid, rangeError: orderError }} />
      </div>}
    </div>
    <button className="sp-date-trigger" type="button" ref={trigger} aria-label={`Календарь: ${label}`}
      aria-haspopup="dialog" aria-expanded={open} aria-controls={open ? `${id}-calendar` : undefined}
      onClick={() => open ? close(true) : setSelection('start')}>Календарь</button>
    {open && <DateCalendar id={`${id}-calendar`} initialDay={startDay || endDay || localToday()} start={startDay}
      end={endDay} selection={selection} startLabel={startLabel} endLabel={endLabel} onTarget={setSelection}
      onPick={pick} onClose={() => close(true)} />}
  </fieldset>;
}

/** Values use wire format. Incomplete edits stay visible and block native form submission. */
export function DateTimeField({ label, value = '', onChange, kind = 'local', offset, required, disabled, invalid }) {
  const draft = useDateDraft(value ?? '', kind, offset, required, onChange);
  return <DateControl {...{ label, start: draft, kind, required, disabled, invalid }} />;
}

/** Supply start/end strings; onDraftChange reports whether an endpoint edit is not representable on the wire. */
export function DateTimePeriod({ label, value, onChange, kind = 'local', offset, required, disabled, invalid,
  startLabel = 'Начало', endLabel = 'Конец', onDraftChange }) {
  const startValue = value?.start ?? '';
  const endValue = value?.end ?? '';
  const start = useDateDraft(startValue, kind, offset, required, next => onChange({ ...value, start: next, end: endValue }),
    invalidDraft => onDraftChange?.('start', invalidDraft));
  const end = useDateDraft(endValue, kind, offset, required, next => onChange({ ...value, start: startValue, end: next }),
    invalidDraft => onDraftChange?.('end', invalidDraft));
  return <DateControl {...{ label, startLabel, endLabel, start, end, kind, required, disabled, invalid }} />;
}
