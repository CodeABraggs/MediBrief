import { useEffect, useState } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { api } from '../api';
import { formatDateTime } from '../format';
import type { QueueItem, ReportDetail, VisitDetail } from '../types';
import { briefSections, chiefConcern } from '../visitBrief';
import BriefMarkdown from './BriefMarkdown';
import { ReportViewer } from './ReportFile';

export default function VisitComparison({ visits, earlierId, laterId, onChange }: {
  visits: QueueItem[];
  earlierId: number;
  laterId: number;
  onChange: (field: 'earlier' | 'later', id: number) => void;
}) {
  const location = useLocation();
  const [details, setDetails] = useState<[VisitDetail, VisitDetail] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [report, setReport] = useState<ReportDetail | null>(null);
  const patientId = visits[0].patientId;
  useEffect(() => {
    let active = true;
    setDetails(null);
    setError(null);
    Promise.all([api.visit(earlierId), api.visit(laterId)]).then((result) => {
      if (result.some((visit) => visit.patient.id !== patientId)) throw new Error('These visits could not be matched to this patient.');
      if (active) setDetails(result);
    }).catch((err) => {
      if (active) setError(err instanceof Error ? err.message : 'Could not load the selected visits.');
    });
    return () => { active = false; };
  }, [earlierId, laterId, patientId, attempt]);

  const pair = details?.[0].visitId === earlierId && details[1].visitId === laterId ? details : null;
  const from = { from: location.pathname + location.search };
  return <div className="visit-comparison">
    <div className="comparison-controls">
      {(['earlier', 'later'] as const).map((field) => <label key={field}>
        {field === 'earlier' ? 'First visit' : 'Second visit'}
        <select value={field === 'earlier' ? earlierId : laterId} onChange={(event) => onChange(field, Number(event.target.value))}>
          {visits.map((visit) => <option key={visit.visitId} value={visit.visitId}
            disabled={visit.visitId === (field === 'earlier' ? laterId : earlierId)}>
            {formatDateTime(visit.submittedAt)} · #{visit.visitId}
          </option>)}
        </select>
      </label>)}
    </div>
    {error && <div className="alert alert-error" role="alert">{error} <button type="button" className="btn"
      onClick={() => setAttempt((value) => value + 1)}>Try again</button></div>}
    {!pair && !error && <p className="muted" role="status">Loading selected visits…</p>}
    {pair && <table className="comparison-table">
      <caption className="visually-hidden">Comparison of the selected patient visits</caption>
      <thead><tr>{pair.map((visit) => <th key={visit.visitId} scope="col">
        <Link to={`/visits/${visit.visitId}`} state={from}>{formatDateTime(visit.submittedAt)}</Link>
        <small>Visit #{visit.visitId}</small>
      </th>)}</tr></thead>
      <tbody>
        <tr>{pair.map((visit) => {
          const chief = chiefConcern(visit);
          return <td key={visit.visitId}>
            <h3>Chief complaint</h3>
            {chief ? <BriefMarkdown text={chief.text} visit={visit} onOpenReport={setReport} /> : <p className="muted">No chief complaint recorded.</p>}
          </td>;
        })}</tr>
        {[{ group: 2, heading: 'Reported medications' }, { group: 3, heading: 'Report findings' }].map(({ group, heading }) =>
          <tr key={group}>{pair.map((visit) => {
            const sections = visit.summary ? briefSections(visit.summary).filter((section) => section.group === group) : [];
            return <td key={visit.visitId}>
              <h3>{heading}</h3>
              {sections.length ? sections.map(({ body, index }) => <BriefMarkdown key={index} text={body} visit={visit} onOpenReport={setReport} />)
                : <p className="muted">{visit.summary ? 'No section recorded in the brief.' : 'Visit brief is unavailable.'}</p>}
              {group === 3 && visit.reports.length > 0 && <ul className="comparison-sources">
                {visit.reports.map((source) => <li key={source.id}>
                  <button type="button" className="brief-source" onClick={() => setReport(source)}>{source.originalFilename}</button>
                  <small>{source.reportDate ?? 'Report date unavailable'}</small>
                  {source.extractedText && <details><summary>Extracted text</summary><p>{source.extractedText}</p></details>}
                </li>)}
              </ul>}
            </td>;
          })}</tr>)}
      </tbody>
    </table>}
    {report && <ReportViewer key={report.id} report={report} onClose={() => setReport(null)} />}
  </div>;
}
