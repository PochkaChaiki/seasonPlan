import { reportErrorMessage } from './reportingApi.js';
import { blockerLabel } from './reportLabels.js';

function fieldMessage(field, value) {
  switch (field) {
    case 'completion': return String(value).split(',').map((code) => blockerLabel(code.trim())).join(' ');
    case 'incidents': return 'Закройте критические инциденты перед архивированием.';
    case 'status': return 'Обновите состояние сезона перед повтором.';
    case 'report': {
      if (String(value).startsWith('source data changed')) return 'Исходные данные изменились. Сформируйте новую версию.';
      if (String(value).startsWith('only the latest draft')) return 'Выберите последнюю версию отчёта.';
      if (String(value).includes('approved')) return 'Для этой операции утвердите последнюю версию отчёта.';
      return 'Обновите отчёт и проверьте выбранную версию.';
    }
    case 'sourceReportId': return 'Выберите исходную версию отчёта.';
    default: return '';
  }
}

export default function ReportError({ error }) {
  if (!error) return null;
  const messages = [...new Set(Object.entries(error.errors ?? {}).flatMap(([field, value]) =>
    (Array.isArray(value) ? value : [value]).map((message) => fieldMessage(field, message)).filter(Boolean)))];
  return <div role="alert" className="field-errors">
    <p>{reportErrorMessage(error)}</p>
    {messages.length > 0 && <ul>{messages.map((message) => <li key={message}>{message}</li>)}</ul>}
  </div>;
}
