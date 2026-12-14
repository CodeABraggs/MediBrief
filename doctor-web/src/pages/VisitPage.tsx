import { useEffect, useId, useMemo, useState } from 'react';
import { Link, useLocation, useParams } from 'react-router-dom';
import { api } from '../api';
import Icon from '../components/Icon';
import ClinicalBriefing, { BriefHeader } from '../components/ClinicalBriefing';
import ConsultationNotes from '../components/ConsultationNotes';
import Markdown from '../components/Markdown';
import { ReportViewer } from '../components/ReportFile';
import StatusBadge from '../components/StatusBadge';
import { formatDateTime, initials, patientLine, titleCase } from '../format';
import type { AgentLog, CaseEntryType, HealthProfile, ReportDetail, VisitDetail } from '../types';

export default function VisitPage() {
  const visitId = Number(useParams().id);
  return <VisitRecord key={visitId} visitId={visitId} />;
}

function VisitRecord({ visitId }: { visitId: number }) {
  const location = useLocation();
  const view = new URLSearchParams(location.search).get('view');
  const responses = view === 'responses';
  const consultation = view === 'consultation';
  const source = typeof location.state?.from === 'string' ? location.state.from : '';
  const back = /^\/(?:\?|$|history(?:\?|$)|patients\/\d+(?:\?|$))/.test(source) ? source : '/';
  const backLabel = back.startsWith('/history') ? 'Visit history' : back.startsWith('/patients') ? 'Patient timeline' : 'Overview';
  const [visit, setVisit] = useState<VisitDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [retrying, setRetrying] = useState(false);
  const [retryError, setRetryError] = useState<string | null>(null);
  const [traceOpen, setTraceOpen] = useState(false);
  const [traceRevision, setTraceRevision] = useState(0);

  useEffect(() => {
    let active = true;
    api.visit(visitId).then((value) => { if (active) setVisit(value); })
      .catch((err) => { if (active) setError(err instanceof Error ? err.message : 'Could not load this visit'); });
    return () => { active = false; };
  }, [visitId]);

  const responseTarget = responses && location.hash.startsWith('#response-') ? location.hash.slice(1) : '';
  const hasVisit = visit !== null;
  useEffect(() => {
    if (!hasVisit || !responseTarget) return;
    const target = document.getElementById(responseTarget);
    target?.focus({ preventScroll: true });
    target?.scrollIntoView({ block: 'start' });
  }, [hasVisit, responseTarget, location.key]);

  async function retrySummary() {
    setRetrying(true);
    setRetryError(null);
    try {
      setVisit(await api.retryVisit(visitId));
    } catch (err) {
      setRetryError(err instanceof Error ? err.message : 'Could not retry this visit.');
      api.visit(visitId).then(setVisit).catch(() => {});
    } finally {
      setTraceRevision((previous) => previous + 1);
      setRetrying(false);
    }
  }

  const backLink = <Link to={back} state={location.state?.returnState} className="back-link"><Icon name="back" /> {backLabel}</Link>;
  if (error) return <>{backLink}<div className="alert alert-error" role="alert">{error}</div></>;
  if (!visit) return <>{backLink}<p className="muted" role="status">Loading visit…</p></>;

  const patient = visit.patient;
  const demographics = [patientLine(patient.age, patient.gender), patient.place].filter(Boolean).join(' · ');

  return (
    <>
      {backLink}
      <header className="card visit-head">
        <div className="visit-identity">
          <span className="avatar avatar-large" aria-hidden="true">{initials(patient.fullName)}</span>
          <div>
            <h1>{patient.fullName ?? 'Patient #' + patient.id}</h1>
            {demographics && <p className="muted">{demographics}</p>}
          </div>
        </div>
        <div className="visit-meta">
          <StatusBadge status={visit.status} />
          <p className="muted small">Visit #{visit.visitId} · Submitted {formatDateTime(visit.submittedAt)}</p>
          {backLabel !== 'Patient timeline' &&
            <Link className="small" to={'/patients/' + patient.id}>View patient timeline</Link>}
        </div>
      </header>

      <div className="consultation-record">
          <section className="card visit-document" aria-label="Visit record">
            <nav className="document-tabs" aria-label="Visit record views">
              <Link to={{ pathname: location.pathname }} state={location.state}
                aria-current={responses || consultation ? undefined : 'page'}><Icon name="file" /> AI summary</Link>
              <Link to={{ pathname: location.pathname, search: '?view=responses' }} state={location.state}
                aria-current={responses ? 'page' : undefined}><Icon name="message" /> Patient responses</Link>
              <Link to={{ pathname: location.pathname, search: '?view=consultation' }} state={location.state}
                aria-current={consultation ? 'page' : undefined}><Icon name="medication" /> Consultation notes</Link>
            </nav>
            {!consultation && <div className="document-body">
              {responses ? <PatientResponses visit={visit} /> : (
                <>
                  <SummaryBody visit={visit} />
                  {visit.canRetry && (
                    <button type="button" className="btn btn-primary retry-summary" disabled={retrying} onClick={retrySummary}>
                      <Icon name="refresh" />{retrying ? 'Retrying summary…' : 'Retry summary'}
                    </button>
                  )}
                  {retryError && <p className="alert alert-error" role="alert">{retryError}</p>}
                </>
              )}
            </div>}
            <ConsultationNotes visitId={visitId} visible={consultation} initial={visit.consultation}
              currentMedicineNames={visit.summary?.briefing?.currentMedication.items.map(medicine => medicine.name) ?? []} />
          </section>
          <details className="card visit-trace" onToggle={(event) => setTraceOpen(event.currentTarget.open)}>
            <summary><Icon name="activity" /> AI activity</summary>
            {traceOpen && <VisitTrace key={traceRevision} visitId={visitId} />}
          </details>
      </div>
    </>
  );
}

function SummaryBody({ visit }: { visit: VisitDetail }) {
  const headingId = useId();
  if (visit.summary?.briefing) {
    return <ClinicalBriefing briefing={visit.summary.briefing} reports={visit.reports} />;
  }
  if (visit.summary) {
    return (
      <article className="clinical-brief" aria-labelledby={headingId}>
        <BriefHeader id={headingId} />
        <div className="brief-layout brief-legacy">
          {visit.summary.warnings.length > 0 && (
            <div className="alert alert-warn">
              <strong>Values to verify ({visit.summary.warnings.length})</strong>
              <ul>{visit.summary.warnings.map((warning, index) => <li key={index}>{warning}</li>)}</ul>
            </div>
          )}
          {visit.summary.sections.map(({ title, body }, index) => (
            <details open className="brief-section" key={index}>
              <summary><h3><span className="brief-section-icon"><Icon name="file" /></span>{title}
                <Icon className="brief-chevron" name="chevron" /></h3></summary>
              <div className="brief-section-content"><Markdown text={body} /></div>
            </details>
          ))}
          {visit.summary.sections.length === 0 && <p className="brief-empty">No summary sections are available.</p>}
        </div>
      </article>
    );
  }
  if (visit.status === 'FAILED') {
    return <p className="alert alert-error">{visit.failureReason ?? 'The AI could not complete the summary.'}</p>;
  }
  if (visit.status === 'READY') return <p className="muted">No summary was saved for this visit.</p>;
  return <p className="muted">{visit.status === 'REVIEW'
    ? 'The summary will be available after the patient submits their review.'
    : 'The pre-visit summary is still being prepared.'}</p>;
}

function PatientResponses({ visit }: { visit: VisitDetail }) {
  const descriptionEdit = latest(visit, 'DESCRIPTION_EDIT');
  return (
    <>
      <section className="response-section" id="response-description" tabIndex={-1}>
        <h2>Visit description</h2>
        {visit.intakeSourceVisitId != null && <p className="muted small">Reused from visit #{visit.intakeSourceVisitId}</p>}
        {descriptionEdit || visit.transcript ? <blockquote className="quote">{descriptionEdit ?? visit.transcript}</blockquote>
          : <p className="muted">No description is available.</p>}
        {descriptionEdit && visit.transcript && <details className="response-original">
          <summary>Original description before correction</summary><blockquote>{visit.transcript}</blockquote>
        </details>}
      </section>
      <section className="response-section">
        <h2>Intake and follow-up answers</h2>
        <PatientAnswers visit={visit} />
      </section>
      <section className="response-section">
        <h2>Attached documents <span className="muted small">({visit.reports.length})</span></h2>
        <ReportsTab reports={visit.reports} />
      </section>
      <SharedHealthHistory visit={visit} />
    </>
  );
}

const profileFields: [keyof HealthProfile, string][] = [
  ['knownConditions', 'Long-term conditions'], ['medicalHistory', 'Medical history'],
  ['familyHistory', 'Family history'], ['otherHealthInfo', 'Other health information'], ['place', 'Location'],
];

function SharedHealthHistory({ visit }: { visit: VisitDetail }) {
  const shared = visit.caseLog.some((entry) => entry.type === 'PATIENT_PROFILE');
  const current = shared && profileFields.some(([field]) => visit.patient[field]);
  const versions = visit.patient.healthHistoryVersions ?? [];
  if (!current && versions.length === 0) return null;

  return <section className="response-section" id="response-profile" tabIndex={-1}>
    <h2>Shared health history</h2>
    {current && <HealthHistoryDetails title="Current health profile" profile={visit.patient} />}
    {versions.map((version) => <HealthHistoryDetails key={version.id} profile={version.profile}
      title={version.label + ' · ' + formatDateTime(version.createdAt)} />)}
  </section>;
}

function HealthHistoryDetails({ title, profile }: { title: string; profile: HealthProfile }) {
  return <details className="history-version">
    <summary>{title}</summary>
    <dl className="consultation-questions">
      {profileFields.map(([field, label]) => profile[field] && (
        <div key={field}><dt>{label}</dt><dd>{profile[field]}</dd></div>
      ))}
    </dl>
  </details>;
}

function ReportsTab({ reports }: { reports: ReportDetail[] }) {
  const [search, setSearch] = useState('');
  const [type, setType] = useState('');
  const [open, setOpen] = useState<ReportDetail | null>(null);

  const types = useMemo(() => [...new Set(reports.map((r) => r.reportType).filter(Boolean))] as string[], [reports]);
  const shown = reports.filter((r) => {
    const haystack = `${r.originalFilename} ${r.reportType ?? ''} ${r.reportDate ?? ''} ${r.extractedText ?? ''}`;
    return (!type || r.reportType === type) && haystack.toLowerCase().includes(search.toLowerCase());
  });

  if (reports.length === 0) return <p className="muted">The patient did not attach any reports.</p>;
  const label = (t: string | null) => (t === 'MEDICINE' ? 'Medicine photo' : titleCase(t));

  return (
    <>
      <div className="report-filters">
        <input placeholder="Search by name, date or test…" value={search} onChange={(e) => setSearch(e.target.value)}
               aria-label="Search reports" />
        <select value={type} onChange={(e) => setType(e.target.value)} aria-label="Report type">
          <option value="">All types</option>
          {types.map((t) => <option key={t} value={t}>{label(t)}</option>)}
        </select>
      </div>

      {shown.length > 0 && <div className="report-register" role="region" tabIndex={0} aria-label="Attached documents table">
        <table className="brief-table">
          <thead><tr><th scope="col">Document</th><th scope="col">Report date</th>
            <th scope="col">Extraction</th><th scope="col">Original</th></tr></thead>
          <tbody>
            {shown.map(r => <tr key={r.id}>
              <th scope="row">
                <span className="report-register-name"><Icon name="file" />{r.originalFilename}</span>
                {r.reportType && <small>{label(r.reportType)}</small>}
                {(r.extractedText || r.extractionError) && <details className="report-extraction">
                  <summary>{r.extractedText ? 'Extracted text' : 'Extraction details'}</summary>
                  <pre>{r.extractedText ?? r.extractionError}</pre>
                </details>}
              </th>
              <td>{r.reportDate ? <time dateTime={r.reportDate}>{r.reportDate}</time> : '—'}</td>
              <td><ConfidenceBadge report={r} /></td>
              <td><button type="button" className="btn btn-ghost" onClick={() => setOpen(r)}
                aria-label={`Open original ${r.originalFilename}`}>Open <Icon name="arrow" /></button></td>
            </tr>)}
          </tbody>
        </table>
      </div>}
      {shown.length === 0 && <p className="muted">No reports match.</p>}

      {open && <ReportViewer report={open} onClose={() => setOpen(null)} />}
    </>
  );
}

function ConfidenceBadge({ report }: { report: ReportDetail }) {
  if (report.extractionStatus === 'FAILED') return <span className="badge badge-bad">Could not read</span>;
  if (report.extractionStatus === 'PENDING') return <span className="badge badge-wait">Reading…</span>;
  if (!report.extractionConfidence) return <span className="badge badge-neutral">Extracted</span>;
  const tone = report.extractionConfidence === 'HIGH' ? 'ok' : report.extractionConfidence === 'LOW' ? 'bad' : 'wait';
  return <span className={`badge badge-${tone}`}>{titleCase(report.extractionConfidence)} confidence</span>;
}

function PatientAnswers({ visit }: { visit: VisitDetail }) {
  const pairs: { id: number; question: string; answer?: string; correction?: string; clarification: boolean }[] = [];
  for (const entry of visit.caseLog) {
    if (entry.type === 'QUESTION' || entry.type === 'CLARIFICATION_QUESTION') {
      pairs.push({ id: entry.sequenceNo, question: entry.content, clarification: entry.type === 'CLARIFICATION_QUESTION' });
    } else if (entry.type === 'ANSWER' && pairs.length) {
      pairs[pairs.length - 1].answer = entry.content;
    } else if (entry.type === 'ANSWER_EDIT') {
      const match = /^Q(\d+):\s?([\s\S]*)$/.exec(entry.content);
      const pair = match && pairs[Number(match[1]) - 1];
      if (pair) pair.correction = match[2];
    }
  }
  if (!pairs.length) return <p className="muted">No questions were asked.</p>;
  return <dl className="consultation-questions">{pairs.map((pair, index) => (
    <div key={pair.id} id={`response-answer-${index + 1}`} tabIndex={-1}>
      <dt><span className="muted small">Answer {index + 1}{pair.clarification ? ' · Intake clarification' : ''}</span>{pair.question}</dt>
      <dd>{pair.correction ?? pair.answer ?? 'Awaiting answer'}</dd>
      {pair.correction != null && pair.answer != null && <dd>
        <details className="response-original"><summary>Original answer before correction</summary><p>{pair.answer}</p></details>
      </dd>}
    </div>
  ))}</dl>;
}

function latest(visit: VisitDetail, type: CaseEntryType): string | null {
  return visit.caseLog.filter((entry) => entry.type === type).at(-1)?.content ?? null;
}

function VisitTrace({ visitId }: { visitId: number }) {
  const [logs, setLogs] = useState<AgentLog[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    let active = true;
    api.agentLogs(visitId).then((value) => { if (active) setLogs(value); })
      .catch(() => { if (active) setError('Could not load AI activity.'); });
    return () => { active = false; };
  }, [visitId]);
  if (error) return <p className="alert alert-error" role="alert">{error}</p>;
  return logs ? <TraceTab logs={logs} /> : <p className="muted" role="status">Loading AI activity…</p>;
}

const AGENT_INFO: Record<string, string> = {
  ReportExtractor: 'Read an uploaded report with the vision model',
  Transcriber: "Turned the patient's voice into text",
  SummaryAgent: 'Summarised the patient and reports (1st call); added the Q&A to the summary (2nd call)',
  FollowUpAgent: "Acting as the doctor: chose the next question (doctor's own or its own), or that it was done",
  FormatterAgent: "Filled the consultation layout",
};

function TraceTab({ logs }: { logs: AgentLog[] }) {
  if (logs.length === 0) return <p className="muted">No AI calls recorded.</p>;
  return (
    <div className="trace">
      <p className="muted small">
        Every AI call for this visit, in order: which agent ran on which provider and model, what it decided and why,
        and how many tokens it used ({totalTokens(logs).toLocaleString()} in total).
      </p>
      {logs.map((log, i) => (
        <div key={log.id} className={`trace-item ${log.success ? '' : 'failed'}`}>
          <div className="trace-head">
            <span className="step-no">{i + 1}</span>
            <span className="agent-name">{log.agentName}</span>
            <span className="muted small">{AGENT_INFO[log.agentName] ?? ''}</span>
            <span className="spacer" />
            {!log.success && <span className="badge badge-bad">Failed</span>}
            <span className="badge badge-neutral" title="Provider / model">
              {log.provider ? `${titleCase(log.provider)} · ` : ''}{log.model}
            </span>
            <span className="muted small" title={tokenTitle(log)}>
              {log.totalTokens != null ? `${log.totalTokens.toLocaleString()} tokens · ` : ''}
              {((log.latencyMs ?? 0) / 1000).toFixed(1)} s
            </span>
          </div>
          {log.reasoning && <div><strong className="small">Why: </strong>{log.reasoning}</div>}
          <details>
            <summary>Input</summary>
            <pre>{log.inputText}</pre>
          </details>
          <details>
            <summary>Output</summary>
            <pre>{prettyJson(log.outputText)}</pre>
          </details>
        </div>
      ))}
    </div>
  );
}

function totalTokens(logs: AgentLog[]): number {
  return logs.reduce((sum, l) => sum + (l.totalTokens ?? 0), 0);
}

function tokenTitle(log: AgentLog): string {
  if (log.totalTokens == null) return 'This API does not report tokens';
  return `Prompt ${log.promptTokens ?? '?'} + answer ${log.completionTokens ?? '?'} = ${log.totalTokens} tokens`;
}

/** Agent outputs are JSON; indent them so they are readable. */
function prettyJson(text: string | null): string {
  if (!text) return '';
  try {
    return JSON.stringify(JSON.parse(text.replace(/^```(json)?|```$/g, '').trim()), null, 2);
  } catch {
    return text;
  }
}
