const wirePattern = /^(\d{4}-\d{2}-\d{2})(?:T(\d{2}:\d{2})(?::(\d{2})(?:\.(\d{1,9}))?)?(Z|[+-]\d{2}:\d{2})?)?$/;
const minutePattern = /^(?:[01]\d|2[0-3]):[0-5]\d$/;
const dayPattern = /^(\d{2})\.(\d{2})\.(\d{4})$/;
const offsetPattern = /^([+-])(\d{2}):([0-5]\d)$/;

function offsetMinutes(offset) {
  if (offset === 'Z' || offset === '') return 0;
  const match = offsetPattern.exec(offset);
  if (!match) return NaN;
  const [, sign, hours, minutes] = match;
  const total = Number(hours) * 60 + Number(minutes);
  return total <= 18 * 60 ? total * (sign === '-' ? -1 : 1) : NaN;
}

export function formatOffset(offset) {
  if (!offset || !Number.isFinite(offsetMinutes(offset))) return '';
  return offset === 'Z' ? 'UTC' : `UTC${offset}`;
}

export function utcDay(year, month, day) {
  const result = new Date(0);
  result.setUTCFullYear(year, month, day);
  return result;
}

export function dayKey(day) {
  return day.toISOString().slice(0, 10);
}

export function dayFromKey(key) {
  const [year, month, day] = key.split('-').map(Number);
  return utcDay(year, month - 1, day);
}

export function localToday() {
  const now = new Date();
  return dayKey(utcDay(now.getFullYear(), now.getMonth(), now.getDate()));
}

function validDay(key) {
  const day = dayFromKey(key);
  return day.getUTCFullYear() > 0 && dayKey(day) === key;
}

export function readManualDay(date) {
  const match = dayPattern.exec(date.trim());
  if (!match) return '';
  const [, day, month, year] = match;
  const key = `${year}-${month}-${day}`;
  return validDay(key) ? key : '';
}

export function manualDay(key) {
  return key.split('-').reverse().join('.');
}

function readWire(value) {
  const match = typeof value === 'string' && wirePattern.exec(value);
  if (!match) return null;
  const [, date, time = '', seconds = '', fraction = '', offset = ''] = match;
  if (!validDay(date) || (time && !minutePattern.test(time)) || (seconds && Number(seconds) > 59)
    || !Number.isFinite(offsetMinutes(offset))) return null;
  return { date, time, seconds, fraction, offset };
}

function kindOf({ time, offset }) {
  return offset ? 'instant' : time ? 'local' : 'date';
}

export function readDateTime(value, kind) {
  const wire = readWire(value);
  return wire && kindOf(wire) === kind
    ? { date: manualDay(wire.date), time: wire.time, offset: wire.offset }
    : { date: '', time: '', offset: '' };
}

export function editDateTime(draft, { value, kind, offset, required = false }) {
  const date = draft.date.trim();
  const time = kind === 'date' ? '' : draft.time.trim();
  if (!required && !date && !time) return { value: '' };
  const key = readManualDay(date);
  if (!key) return { field: 'date', error: 'Укажите дату в формате ДД.ММ.ГГГГ.' };
  if (kind === 'date') return { value: key };
  if (!minutePattern.test(time)) return { field: 'time', error: 'Укажите время в формате ЧЧ:ММ.' };
  const original = readWire(value);
  const previous = original && kindOf(original) === kind ? original : null;
  if (previous?.date === key && previous.time === time) return { value };
  const suffix = kind === 'instant' ? previous?.offset || offset : '';
  if (kind === 'instant' && !formatOffset(suffix)) {
    return { field: 'time', error: 'Не задан часовой пояс. Обратитесь к администратору.' };
  }
  // Retain seconds and fraction when the user changes only the date.
  const precision = previous?.time === time && previous.seconds
    ? `:${previous.seconds}${previous.fraction ? `.${previous.fraction}` : ''}`
    : kind === 'instant' ? ':00' : '';
  return { value: `${key}T${time}${precision}${suffix}` };
}

export function formatDateTime(value, { seconds = false } = {}) {
  const wire = readWire(value);
  if (!wire) return '—';
  const date = manualDay(wire.date);
  if (!wire.time) return date;
  const time = wire.time + (seconds && wire.seconds ? `:${wire.seconds}` : '');
  return `${date}, ${time}${wire.offset ? ` (${formatOffset(wire.offset)})` : ''}`;
}

function wholeSeconds({ date, time, seconds, offset }) {
  const [hours = 0, minutes = 0] = time ? time.split(':').map(Number) : [];
  return dayFromKey(date).getTime() / 1000 + (hours * 60 + minutes - offsetMinutes(offset)) * 60 + Number(seconds);
}

export function compareDateTimes(left, right) {
  const a = readWire(left);
  const b = readWire(right);
  if (!a || !b || kindOf(a) !== kindOf(b)) return NaN;
  return wholeSeconds(a) - wholeSeconds(b) || Number(a.fraction.padEnd(9, '0')) - Number(b.fraction.padEnd(9, '0'));
}
