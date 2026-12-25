import { useId, useState } from 'react';
import { knownTalents, talentName } from './workDisplay.js';

const customChoice = 'custom';
const savedChoice = 'saved';

export default function TalentSelector({ label, value, onChange, multiple = false, ...fieldProps }) {
  const id = useId();
  const [addingCustom, setAddingCustom] = useState(false);
  const [customDraft, setCustomDraft] = useState('');
  const [singleCustom, setSingleCustom] = useState(false);
  const hasSavedCustom = !multiple && Boolean(value && !Object.hasOwn(knownTalents, value)) && !singleCustom;
  const selectValue = multiple ? (addingCustom ? customChoice : '') : singleCustom ? customChoice : hasSavedCustom ? savedChoice : value;
  const options = Object.entries(knownTalents).filter(([code]) => !multiple || !value.includes(code));
  function selectedLabel(talent, index) {
    if (Object.hasOwn(knownTalents, talent)) return knownTalents[talent];
    const name = talentName(talent);
    if (name === 'Другой талант') return `${name} (${index + 1})`;
    return `${name} (свой)`;
  }

  function addCustom() {
    if (!customDraft.trim() || value.includes(customDraft)) return;
    onChange([...value, customDraft]);
    setAddingCustom(false); setCustomDraft('');
  }

  return <div className="stack work-talents">
    <label className="field" htmlFor={id}>{label}</label>
    {multiple && value.length > 0 && <ul className="mini-list" aria-label={label}>{value.map((talent, index) => <li className="button-row work-actions" key={talent}>
      <span>{selectedLabel(talent, index)}</span>
      <button type="button" aria-label={`Удалить талант: ${selectedLabel(talent, index)}`} onClick={() => onChange(value.filter(item => item !== talent))}>Удалить</button>
    </li>)}</ul>}
    <select id={id} {...fieldProps} aria-label={multiple ? 'Добавить талант' : undefined} value={selectValue} required={!multiple || value.length === 0}
      onChange={event => {
        const next = event.target.value;
        if (multiple) {
          setAddingCustom(next === customChoice); setCustomDraft('');
          if (next && next !== customChoice && !value.includes(next)) onChange([...value, next]);
        } else {
          setSingleCustom(next === customChoice);
          onChange(next === customChoice ? (singleCustom ? value : '') : next);
        }
      }}>
      <option value="">{multiple && value.length ? 'Добавить ещё талант' : 'Выберите талант'}</option>
      {options.map(([code, name]) => <option key={code} value={code}>{name}</option>)}
      {hasSavedCustom && <option value={savedChoice} disabled>{talentName(value)} (сохранённый)</option>}
      <option value={customChoice}>Свой вариант</option>
    </select>
    {singleCustom && <label className="field">Свой талант<input required maxLength={120} value={value}
      onChange={event => onChange(event.target.value)} /></label>}
    {addingCustom && multiple && <>
      <label className="field">Свой талант<input required maxLength={120} value={customDraft}
        onChange={event => setCustomDraft(event.target.value)}
        ref={element => element?.setCustomValidity('Добавьте свой талант или отмените ввод.')}
        onKeyDown={event => { if (event.key === 'Enter') { event.preventDefault(); addCustom(); } }} /></label>
      <div className="button-row">
        <button type="button" disabled={!customDraft.trim() || value.includes(customDraft)} onClick={addCustom}>Добавить свой талант</button>
        <button type="button" onClick={() => { setAddingCustom(false); setCustomDraft(''); }}>Отменить ввод</button>
      </div>
    </>}
  </div>;
}
