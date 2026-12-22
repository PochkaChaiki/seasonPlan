import { describe, expect, it } from 'vitest';
import { compareDateTimes, editDateTime, formatDateTime } from './dateTime.js';

const edit = (date, time, options = {}) => editDateTime({ date, time }, { value: '', kind: 'local', ...options });

describe('editDateTime', () => {
  it('accepts leap days, early years and the last minute of a day', () => {
    expect(edit('29.02.2000', '23:59').value).toBe('2000-02-29T23:59');
    expect(edit('01.01.0001', '00:00').value).toBe('0001-01-01T00:00');
    expect(edit('29.02.2028', '', { kind: 'date' }).value).toBe('2028-02-29');
  });

  it.each(['29.02.1900', '31.04.2027', '00.01.2027', '01.13.2027', '01.01.0000', '1.02.2027', '2027-02-01'])(
    'rejects invalid date %s without normalizing it', date => expect(edit(date, '10:00').field).toBe('date')
  );

  it.each(['24:00', '10:60', '9:05', '09:05:12', 'T09:05', ''])(
    'rejects invalid or incomplete time %s', time => expect(edit('01.03.2027', time).field).toBe('time')
  );

  it('keeps the original wire value and offset, and preserves unchanged time precision when only the day changes', () => {
    const value = '2027-03-01T09:05:12.123456789+05:30';
    const options = { value, kind: 'instant', offset: 'Z' };
    expect(edit('01.03.2027', '09:05', options).value).toBe(value);
    expect(edit('02.03.2027', '09:05', options).value).toBe('2027-03-02T09:05:12.123456789+05:30');
    expect(edit('02.03.2027', '09:06', options).value).toBe('2027-03-02T09:06:00+05:30');
  });

  it('requires an explicit offset for a new instant and never appends one to a local value', () => {
    expect(edit('01.03.2027', '09:05', { kind: 'instant' }).error).toMatch(/часов/);
    expect(edit('01.03.2027', '09:05', { kind: 'instant', offset: '+18:01' }).error).toMatch(/часов/);
    expect(edit('01.03.2027', '09:05', { kind: 'instant', offset: 'Z' }).value).toBe('2027-03-01T09:05:00Z');
    expect(edit('01.03.2027', '09:05').value).toBe('2027-03-01T09:05');
  });
});

describe('formatDateTime', () => {
  it('shows Russian date and minute text without converting the offset or normalizing local time', () => {
    expect(formatDateTime('2027-03-01')).toBe('01.03.2027');
    expect(formatDateTime('2027-03-28T02:25:12.999')).toBe('28.03.2027, 02:25');
    expect(formatDateTime('2027-03-01T23:59:07+05:30')).toBe('01.03.2027, 23:59 (UTC+05:30)');
    expect(formatDateTime('2027-03-01T23:59:07.999Z', { seconds: true })).toBe('01.03.2027, 23:59:07 (UTC)');
    expect(formatDateTime('2027-03-01T09:05', { seconds: true })).toBe('01.03.2027, 09:05');
    expect(formatDateTime('2027-02-30T09:05Z')).toBe('—');
    expect(formatDateTime(null)).toBe('—');
  });
});

describe('compareDateTimes', () => {
  it('compares nanoseconds without rounding and instants without comparing their wall-clock text', () => {
    expect(compareDateTimes('2027-03-01T10:00:00.123456788', '2027-03-01T10:00:00.123456789')).toBeLessThan(0);
    expect(compareDateTimes('2027-03-01T10:00:00+03:00', '2027-03-01T07:00:00Z')).toBe(0);
    expect(compareDateTimes('2027-03-01T10:00:00+03:00', '2027-03-01T08:00:00Z')).toBeLessThan(0);
  });
});
