import { reportErrorMessage } from './reportingApi.js';

export default function ReportError({ error }) {
  if (!error) return null;
  return <div role="alert" className="field-errors">
    <p>{reportErrorMessage(error)}</p>
    {Object.entries(error.errors ?? {}).map(([field, messages]) => <div key={field}>
      <span>{field}</span>
      <ul>{(Array.isArray(messages) ? messages : [messages]).map((message, index) => <li key={index}>{String(message)}</li>)}</ul>
    </div>)}
  </div>;
}
