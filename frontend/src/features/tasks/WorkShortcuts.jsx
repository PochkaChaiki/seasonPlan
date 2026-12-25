import { NavLink } from 'react-router-dom';

export default function WorkShortcuts({ participant, coordinator }) {
  if (!participant && !coordinator) return null;
  return <nav className="button-row work-shortcuts" aria-label="Работа и таланты">
    {participant && <>
      <NavLink className="back-link" to="/my-tasks">Мои задачи</NavLink>
      <NavLink className="back-link" to="/free-tasks">Свободные задачи</NavLink>
      <NavLink className="back-link" to="/my-talents">Мои таланты</NavLink>
    </>}
    {coordinator && <NavLink className="back-link" to="/participants">Участники</NavLink>}
  </nav>;
}
