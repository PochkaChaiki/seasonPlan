import { afterEach, describe, expect, it, vi } from 'vitest';
import { setCsrfToken } from '../../api/lifecycleApi.js';
import { reportingApi } from './reportingApi.js';

afterEach(() => { vi.restoreAllMocks(); setCsrfToken(null); });

describe('reportingApi', () => {
  it('uses exact report commands, encoded identifiers and shared session CSRF', async () => {
    setCsrfToken('session-token', 'X-CSRF');
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (url) => Response.json(url.endsWith('/archive')
      ? { id: 'plan-id', status: 'ARCHIVED' }
      : { id: 'report-id', version: 1, title: 'Итог', status: 'DRAFT', snapshot: {}, blockers: [] }));
    await reportingApi.generate('plan/1', 'Итог');
    await reportingApi.present('plan/1', 'report-1', 'Представление');
    await reportingApi.approve('plan/1', 'report/1');
    await reportingApi.archive('plan/1');
    expect(fetchMock.mock.calls.map(([url]) => url)).toEqual([
      '/api/season-plans/plan%2F1/reports', '/api/season-plans/plan%2F1/reports/presentation',
      '/api/season-plans/plan%2F1/reports/report%2F1/approve', '/api/season-plans/plan%2F1/reports/archive'
    ]);
    expect(fetchMock.mock.calls[0][1]).toMatchObject({ method: 'POST', credentials: 'include', headers: { 'X-CSRF': 'session-token' } });
    expect(JSON.parse(fetchMock.mock.calls[1][1].body)).toEqual({ sourceReportId: 'report-1', title: 'Представление' });
  });

  it.each([
    ['getPlan', ['plan-1']], ['historyPage', ['plan-1']], ['version', ['plan-1', 1]],
    ['kpis', ['plan-1', 1]], ['comparison', ['plan-1']],
    ['generate', ['plan-1', 'Итог']], ['present', ['plan-1', 'report-1', 'Итог']],
    ['approve', ['plan-1', 'report-1']], ['archive', ['plan-1']]
  ])('rejects malformed %s responses instead of crashing the view', async (method, args) => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(Response.json({}));
    await expect(reportingApi[method](...args)).rejects.toThrow('формат');
  });

  it.each(['HTML', 'PDF'])('downloads %s as an attachment, never as embedded HTML', async (format) => {
    const createObjectURL = vi.fn(() => 'blob:report');
    const revokeObjectURL = vi.fn();
    vi.stubGlobal('URL', class extends URL {
      static createObjectURL = createObjectURL;
      static revokeObjectURL = revokeObjectURL;
    });
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function () {
      expect(this.download).toBe(`server-report.${format.toLowerCase()}`);
      expect(this.href).toContain('blob:report');
      expect(this.target).not.toBe('_blank');
    });
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response('<script>unsafe()</script>', {
      headers: { 'Content-Type': format === 'PDF' ? 'application/pdf' : 'text/html; charset=UTF-8',
        'Content-Disposition': `attachment; filename="server-report.${format.toLowerCase()}"` }
    }));
    try {
      await reportingApi.download('plan-1', 3, format);
      expect(fetchMock).toHaveBeenCalledWith(`/api/season-plans/plan-1/reports/versions/3/export?format=${format}`, expect.objectContaining({ credentials: 'include' }));
      expect(click).toHaveBeenCalledOnce();
      expect(createObjectURL).toHaveBeenCalledOnce();
      expect(document.querySelector('a[download]')).toBeNull();
      await vi.waitFor(() => expect(revokeObjectURL).toHaveBeenCalledWith('blob:report'));
    } finally { vi.unstubAllGlobals(); }
  });

  it('does not download error bodies and preserves report policy errors', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(Response.json({ code: 'REPORT_POLICY_UNAVAILABLE' }, { status: 503 }));
    await expect(reportingApi.download('plan-1', 1, 'PDF')).rejects.toMatchObject({ status: 503, code: 'REPORT_POLICY_UNAVAILABLE' });
  });

  it('rejects unexpected successful export content instead of saving a login page as PDF', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response('<html>login</html>', { headers: { 'Content-Type': 'text/html' } }));
    await expect(reportingApi.download('plan-1', 1, 'PDF')).rejects.toThrow('формат');
  });

  it('reports interrupted download bodies in Russian without creating a partial attachment', async () => {
    const response = new Response('', { headers: { 'Content-Type': 'application/pdf', 'Content-Disposition': 'attachment; filename="report.pdf"' } });
    vi.spyOn(response, 'blob').mockRejectedValue(new TypeError('connection terminated'));
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(response);
    await expect(reportingApi.download('plan-1', 1, 'PDF')).rejects.toThrow('соединение');
  });

  it('reports network download errors in Russian', async () => {
    vi.spyOn(globalThis, 'fetch').mockRejectedValue(new TypeError('Failed to fetch'));
    await expect(reportingApi.download('plan-1', 1, 'HTML')).rejects.toThrow('соединение');
  });
});
