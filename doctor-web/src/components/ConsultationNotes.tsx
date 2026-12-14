import { useId, useState, type FormEvent } from 'react';
import { api } from '../api';
import { formatDateTime } from '../format';
import type { Consultation, PrescribedMedication } from '../types';
import Icon from './Icon';
import MedicationDialog from './MedicationDialog';

const MAX_MEDICATIONS = 30;
const medicationFields = ['name', 'strength', 'dose', 'route', 'frequency', 'duration', 'instructions', 'mealTiming'] as const;

function sameMedications(expected: PrescribedMedication[], actual: PrescribedMedication[]) {
  return expected.length === actual.length && expected.every((row, index) =>
    actual[index] && medicationFields.every(field => (row[field] ?? '') === (actual[index][field] ?? '')));
}

export default function ConsultationNotes({ visitId, initial, currentMedicineNames, visible }: {
  visitId: number;
  initial: Consultation | null;
  currentMedicineNames: string[];
  visible: boolean;
}) {
  const [saved, setSaved] = useState(initial);
  const [insights, setInsights] = useState(initial?.insights ?? '');
  const [legacyMedicines, setLegacyMedicines] = useState(initial?.medicines ?? '');
  const [medications, setMedications] = useState(() => Array.isArray(initial?.medications) ? initial.medications : []);
  const [editingRow, setEditingRow] = useState<number | 'new' | null>(null);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const heading = useId();
  const notesId = useId();
  const hasLegacyText = Boolean(initial?.medicines || saved?.medicines || legacyMedicines);
  const savedMedications = Array.isArray(saved?.medications) ? saved.medications : [];
  const dirty = insights !== (saved?.insights ?? '') || legacyMedicines !== (saved?.medicines ?? '')
    || !sameMedications(medications, savedMedications);
  const localNames = [...currentMedicineNames, ...medications.map(medication => medication.name)];

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!dirty || saving) return;
    setSaving(true);
    setError(null);
    try {
      const result = await api.saveConsultation(visitId, {
        insights, medicines: legacyMedicines, medications, revision: saved ? saved.revision : 0,
      });
      if (!result || typeof result.savedAt !== 'string' || !Number.isFinite(Date.parse(result.savedAt))
          || (result.insights ?? '') !== insights || (result.medicines ?? '') !== legacyMedicines) {
        throw new Error('The server did not confirm the note. Your draft is still open.');
      }
      const confirmedMedications = result.medications;
      if (Array.isArray(confirmedMedications)
        ? !sameMedications(medications, confirmedMedications)
        : medications.length > 0 || savedMedications.length > 0) {
        throw new Error('The server did not confirm the medication changes. Your draft is still open.');
      }
      setSaved({ ...result, medications });
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not save the consultation.');
    } finally {
      setSaving(false);
    }
  }

  function updateMedication(medication: PrescribedMedication) {
    if (editingRow === 'new') setMedications(rows => [...rows, medication]);
    else setMedications(rows => rows.map((row, index) => index === editingRow ? medication : row));
    setEditingRow(null);
  }

  return <div hidden={!visible} className="consultation-panel">
    <form className="consultation-editor" onSubmit={save} aria-labelledby={heading}>
      <header className="consultation-heading">
        <span className="consultation-mark"><Icon name="file" /></span>
        <h2 id={heading}>Consultation notes</h2>
      </header>
      <fieldset disabled={saving} className="consultation-fields">
        <label className="consultation-insights" htmlFor={notesId}>
          <strong>Clinical notes</strong>
          <textarea id={notesId} rows={5} maxLength={8000} value={insights}
            onChange={event => setInsights(event.target.value)}
            placeholder="Record findings, assessment and follow-up plans." />
        </label>
        <section className="prescribed-medication" aria-label="Prescribed medications">
          <div className="prescription-heading">
            <h3><Icon name="medication" /> Prescribed medications</h3>
            <button type="button" className="btn btn-primary" disabled={medications.length >= MAX_MEDICATIONS}
              onClick={() => setEditingRow('new')}><Icon name="plus" /> Add medication</button>
          </div>
          {medications.length > 0 ? (
            <div className="prescription-table-scroll" role="region" aria-label="Medication list" tabIndex={0}>
              <table className="prescription-table">
                <thead><tr><th scope="col">Medication</th><th scope="col">Dose</th>
                  <th scope="col">Schedule</th><th scope="col">Duration</th><th scope="col">Actions</th></tr></thead>
                <tbody>{medications.map((medicine, index) => <tr key={index}>
                  <th scope="row">{medicine.name}{medicine.strength && <small>Strength · {medicine.strength}</small>}</th>
                  <td>{medicine.dose}</td>
                  <td>{[medicine.route, medicine.frequency].filter(Boolean).join(' · ') || '—'}
                    {medicine.mealTiming && <small>{medicine.mealTiming === 'BEFORE_FOOD' ? 'Before food' : 'After food'}</small>}
                    {medicine.instructions && <small>{medicine.instructions}</small>}</td>
                  <td>{medicine.duration || '—'}</td>
                  <td><div className="prescription-actions">
                    <button className="btn btn-ghost" type="button" onClick={() => setEditingRow(index)}
                      aria-label={`Edit ${medicine.name}`}>Edit</button>
                    <button className="btn btn-ghost" type="button"
                      onClick={() => setMedications(rows => rows.filter((_, row) => row !== index))}
                      aria-label={`Remove ${medicine.name}`}>Remove</button>
                  </div></td>
                </tr>)}</tbody>
              </table>
            </div>
          ) : <p className="prescription-empty">No medications added to this consultation.</p>}
          {medications.length === MAX_MEDICATIONS && <p className="muted small">Limit of {MAX_MEDICATIONS} medications reached.</p>}
          {hasLegacyText && <details className="consultation-legacy">
            <summary>Previous medication notes</summary>
            <textarea aria-label="Previous medication notes" rows={3} maxLength={8000} value={legacyMedicines}
              onChange={event => setLegacyMedicines(event.target.value)} />
          </details>}
        </section>
      </fieldset>
      <footer className="consultation-save">
        {error && <p className="alert alert-error" role="alert">{error}</p>}
        <div className="consultation-actions">
          <button type="submit" className="btn btn-primary" disabled={!dirty || saving}>
            <Icon name="check" /> {saving ? 'Saving…' : 'Save consultation'}
          </button>
          <span className="muted small" role="status">
            {saving ? 'Saving changes' : dirty ? 'Unsaved changes' : saved ? `Saved ${formatDateTime(saved.savedAt)}` : ''}
          </span>
        </div>
      </footer>
    </form>
    {editingRow !== null && visible && <MedicationDialog
      initial={typeof editingRow === 'number' ? medications[editingRow] : undefined}
      localNames={localNames} onSave={updateMedication} onClose={() => setEditingRow(null)} />}
  </div>;
}
