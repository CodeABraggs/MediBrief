import { Fragment, useEffect, useId, useRef, useState, type FormEvent, type KeyboardEvent } from 'react';
import { api } from '../api';
import type { PrescribedMedication } from '../types';
import Icon from './Icon';

const emptyMedication: PrescribedMedication = {
  name: '', strength: '', dose: '', route: '', frequency: '', duration: '', instructions: '',
  mealTiming: null,
};
const fields = [
  { key: 'dose', label: 'Prescribed dose', limit: 120, placeholder: 'Amount per administration' },
  { key: 'strength', label: 'Product strength', limit: 80, placeholder: 'Strength on the label' },
  { key: 'route', label: 'Route', limit: 80 },
  { key: 'duration', label: 'Duration', limit: 80 },
] as const;

const doseTimes = ['Morning', 'Afternoon', 'Night'];
const mealOptions = [
  { value: null, label: 'Unspecified' },
  { value: 'BEFORE_FOOD', label: 'Before food' },
  { value: 'AFTER_FOOD', label: 'After food' },
] as const;

export default function MedicationDialog({ initial, localNames, onSave, onClose }: {
  initial?: PrescribedMedication;
  localNames: string[];
  onSave: (medication: PrescribedMedication) => void;
  onClose: () => void;
}) {
  const [medication, setMedication] = useState({ ...emptyMedication, ...initial });
  const initialFrequency = initial?.frequency?.trim() ?? '';
  const initialSlots = /^([01])\s*-\s*([01])\s*-\s*([01])$/.exec(initialFrequency)
    ?.slice(1).map(slot => slot === '1');
  const isDaily = initialSlots?.some(Boolean);
  const [useCustom, setUseCustom] = useState(Boolean(initialFrequency) && !isDaily);
  const [dailySchedule, setDailySchedule] = useState(() => initialSlots ?? [false, false, false]);
  const [customFrequency, setCustomFrequency] = useState(() => isDaily ? '' : initialFrequency);
  const [focused, setFocused] = useState(false);
  const [lookupEnabled, setLookupEnabled] = useState(false);
  const [lookup, setLookup] = useState<{ term: string; matches: string[]; failed: boolean } | null>(null);
  const [active, setActive] = useState(-1);
  const dialog = useRef<HTMLDialogElement>(null);
  const nameInput = useRef<HTMLInputElement>(null);
  const listId = useId();
  const titleId = useId();
  const nameId = useId();
  const routeId = useId();
  const term = medication.name.trim();
  const searching = focused && lookupEnabled && term.length >= 2;

  useEffect(() => {
    const node = dialog.current;
    node?.showModal();
    nameInput.current?.focus();
    return () => node?.close();
  }, []);

  useEffect(() => {
    if (!searching) return;
    const controller = new AbortController();
    const timer = window.setTimeout(async () => {
      try {
        const matches = await api.medicationSuggestions(term, controller.signal);
        if (!controller.signal.aborted) setLookup({ term, matches, failed: false });
      } catch {
        if (!controller.signal.aborted) setLookup({ term, matches: [], failed: true });
      }
    }, 260);
    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [searching, term]);

  const currentLookup = lookup?.term === term ? lookup : null;
  const matches = new Map<string, string>();
  if (searching) {
    const prefix = term.toLowerCase();
    for (const name of [...localNames.filter(name => name.toLowerCase().includes(prefix)), ...(currentLookup?.matches ?? [])]) {
      const key = name.toLowerCase();
      if (!matches.has(key)) matches.set(key, name);
    }
  }
  const suggestions = [...matches.values()].slice(0, 8);
  const expanded = searching && suggestions.length > 0;
  const activeOption = active >= 0 && active < suggestions.length ? active : -1;

  function select(name: string) {
    setMedication(value => ({ ...value, name }));
    setLookupEnabled(false);
    setActive(-1);
  }

  function navigateSuggestions(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === 'Escape' && searching) {
      event.preventDefault();
      setLookupEnabled(false);
      setActive(-1);
    } else if (suggestions.length && ['ArrowDown', 'ArrowUp'].includes(event.key)) {
      event.preventDefault();
      const next = event.key === 'ArrowDown' ? activeOption + 1
        : activeOption <= 0 ? suggestions.length - 1 : activeOption - 1;
      setActive(next % suggestions.length);
    } else if (event.key === 'Enter' && activeOption >= 0) {
      event.preventDefault();
      select(suggestions[activeOption]);
    }
  }

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!term || !medication.dose.trim()) return;
    const frequency = useCustom ? customFrequency.trim()
      : dailySchedule.some(Boolean) ? dailySchedule.map(Number).join('-') : '';
    onSave({
      name: term, dose: medication.dose.trim(), strength: (medication.strength ?? '').trim(),
      route: (medication.route ?? '').trim(), frequency, mealTiming: medication.mealTiming ?? null,
      duration: (medication.duration ?? '').trim(), instructions: (medication.instructions ?? '').trim(),
    });
  }

  return <dialog ref={dialog} className="medication-dialog" aria-labelledby={titleId}
    onCancel={event => { event.preventDefault(); onClose(); }}>
    <form onSubmit={submit}>
      <header className="medication-dialog-heading">
        <span className="consultation-mark"><Icon name="medication" /></span>
        <h2 id={titleId}>{initial ? 'Edit medication' : 'Add medication'}</h2>
        <button type="button" className="icon-btn medication-close" onClick={onClose} aria-label="Close medication form">
          <Icon name="close" />
        </button>
      </header>
      <div className="medication-dialog-fields">
        <div className="medication-name">
          <label htmlFor={nameId}>Medication name</label>
          <input id={nameId} ref={nameInput} required maxLength={180} value={medication.name}
            role="combobox" autoComplete="off" aria-autocomplete="list" aria-expanded={expanded}
            aria-controls={expanded ? listId : undefined} aria-activedescendant={activeOption < 0 ? undefined : `${listId}-${activeOption}`}
            onFocus={() => setFocused(true)} onBlur={() => { setFocused(false); setActive(-1); }}
            onChange={event => {
              setMedication(value => ({ ...value, name: event.target.value }));
              setLookupEnabled(true);
              setActive(-1);
            }} onKeyDown={navigateSuggestions} placeholder="Search or enter a medication name" />
          {expanded && <ul id={listId} className="medication-options" role="listbox" aria-label="Medication suggestions">
            {suggestions.map((name, index) => <li key={name} id={`${listId}-${index}`} role="option"
              aria-selected={activeOption === index} onPointerDown={event => event.preventDefault()}
              onClick={() => select(name)}>{name}</li>)}
          </ul>}
          {searching && !expanded && <small className="muted" role="status">
            {!currentLookup ? 'Looking up names…' : currentLookup.failed ? 'Lookup unavailable. You can enter the name manually.'
              : 'No matches. You can enter the name manually.'}
          </small>}
        </div>
        {fields.map(field => <label key={field.key}>
          {field.label}{field.key !== 'dose' && <span className="field-optional">Optional</span>}
          <input required={field.key === 'dose'} maxLength={field.limit} value={medication[field.key] ?? ''}
            placeholder={'placeholder' in field ? field.placeholder : undefined}
            list={field.key === 'route' ? routeId : undefined}
            onChange={event => setMedication(value => ({ ...value, [field.key]: event.target.value }))} />
        </label>)}
        <datalist id={routeId}>{['Oral', 'Topical', 'Inhaled', 'Subcutaneous', 'Intramuscular', 'Intravenous',
          'Ophthalmic', 'Otic', 'Nasal'].map(route => <option key={route} value={route} />)}</datalist>
        <fieldset className="medication-choice">
          <legend>Schedule</legend>
          <div className="medication-choice-buttons">
            <button className="btn" type="button" aria-pressed={!useCustom} onClick={() => setUseCustom(false)}>Daily</button>
            <button className="btn" type="button" aria-pressed={useCustom} onClick={() => setUseCustom(true)}>Custom</button>
          </div>
          {useCustom ? <input aria-label="Custom schedule" maxLength={100} value={customFrequency}
            placeholder="Enter the schedule"
            onChange={event => setCustomFrequency(event.target.value)} /> :
            <div className="medication-dose-times">
              {doseTimes.map((time, index) => <Fragment key={time}>
                {index > 0 && <span aria-hidden="true">–</span>}
                <button className="btn" type="button" aria-label={time} aria-pressed={dailySchedule[index]}
                  onClick={() => setDailySchedule(values => values.map((value, slot) => slot === index ? !value : value))}>
                  <strong>{Number(dailySchedule[index])}</strong><span>{time}</span>
                </button>
              </Fragment>)}
            </div>}
        </fieldset>
        <fieldset className="medication-choice">
          <legend>Food timing</legend>
          <div className="medication-choice-buttons">
            {mealOptions.map(({ value, label }) => <button key={label} className="btn" type="button"
              aria-pressed={(medication.mealTiming ?? null) === value}
              onClick={() => setMedication(current => ({ ...current, mealTiming: value }))}>{label}</button>)}
          </div>
        </fieldset>
        <label className="medication-instructions">
          Extra instructions <span className="field-optional">Optional</span>
          <textarea rows={2} maxLength={300} value={medication.instructions ?? ''}
            onChange={event => setMedication(value => ({ ...value, instructions: event.target.value }))} />
        </label>
      </div>
      <footer className="medication-dialog-footer">
        <button className="btn" type="button" onClick={onClose}>Cancel</button>
        <button className="btn btn-primary" type="submit" disabled={!term || !medication.dose.trim()}>
          {initial ? 'Update medication' : 'Add to consultation'}
        </button>
      </footer>
    </form>
  </dialog>;
}
