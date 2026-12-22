import { useId, useState } from 'react';
import SeasonOverview from './SeasonOverview.jsx';

export default function OverviewDisclosure({ plan, actor, initiallyOpen = false }) {
  const [open, setOpen] = useState(initiallyOpen);
  const id = useId();
  return <>
    <button className="summary-toggle" type="button" aria-expanded={open} aria-controls={id} onClick={() => setOpen(!open)}>
      <span aria-hidden="true">{open ? '▴' : '▾'}</span> {open ? 'Скрыть сводку' : 'Показать сводку'}
    </button>
    <section id={id} className="season-summary" aria-label="Оперативная сводка" hidden={!open}>
      {open && <SeasonOverview plan={plan} actor={actor} />}
    </section>
  </>;
}
