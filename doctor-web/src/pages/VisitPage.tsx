import { useEffect, useMemo, useState, type FormEvent } from 'react';
import { Link, useLocation, useParams } from 'react-router-dom';
import { api } from '../api';
import Icon from '../components/Icon';
import Markdown from '../components/Markdown';
import { ReportThumbnail, ReportViewer } from '../components/ReportFile';
import StatusBadge from '../components/StatusBadge';
import { formatDateTime, initials, patientLine, titleCase } from '../format';
import type { AgentLog, CaseEntryType, Consultation, HealthProfile, ReportDetail, VisitDetail } from '../types';

export default function VisitPage() {
  const visitId = Number(useParams().id);
  return <VisitRecord key={visitId} visitId={visitId} />;
}

function VisitRecord({ visitId }: { visitId: number }) {
  const location = useLocation();
  const responses = new URLSearchParams(location.search).get('view') === 'responses';
  const source = typeof location.state?.from === 'string' ? location.state.from : '';
  const back = /^\/(?:history(?:\?|$)|patients\/\d+(?:\?|$))/.test(source) ? source : '/';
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

  const backLink = <Link to={back} className="back-link"><Icon name="back" /> {backLabel}</Link>;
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

      <div className="consultation-workspace">
        <div className="consultation-record">
          <section className="card visit-document" aria-label="Visit record">
            <nav className="document-tabs" aria-label="Visit record views">
              <Link to={{ pathname: location.pathname }} state={location.state}
                aria-current={responses ? undefined : 'page'}><Icon name="file" /> AI summary</Link>
              <Link to={{ pathname: location.pathname, search: '?view=responses' }} state={location.state}
                aria-current={responses ? 'page' : undefined}><Icon name="message" /> Patient responses</Link>
            </nav>
            <div className="document-body">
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
            </div>
          </section>
          <details className="card visit-trace" onToggle={(event) => setTraceOpen(event.currentTarget.open)}>
            <summary><Icon name="activity" /> AI activity</summary>
            {traceOpen && <VisitTrace key={traceRevision} visitId={visitId} />}
          </details>
        </div>
        <ConsultationForm visitId={visitId} initial={visit.consultation} />
      </div>
    </>
  );
}

function ConsultationForm({ visitId, initial }: { visitId: number; initial: Consultation | null }) {
  const [saved, setSaved] = useState(initial);
  const [insights, setInsights] = useState(initial?.insights ?? '');
  const [medicines, setMedicines] = useState(initial?.medicines ?? '');
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const dirty = insights !== (saved?.insights ?? '') || medicines !== (saved?.medicines ?? '');

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!dirty || saving) return;
    setSaving(true);
    setError(null);
    try {
      setSaved(await api.saveConsultation(visitId, insights, medicines));
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not save the consultation.');
    } finally {
      setSaving(false);
    }
  }

  return (
    <form className="card consultation-form" onSubmit={save} aria-labelledby="consultation-title">
      <h2 id="consultation-title">Consultation notes</h2>
      <label htmlFor="consultation-insights"><span><Icon name="file" /> Clinical insights</span>
        <textarea id="consultation-insights" rows={5} maxLength={8000}
          value={insights} onChange={(event) => setInsights(event.target.value)}
          placeholder="Document your observations and assessment" />
      </label>
      <label htmlFor="consultation-medicines"><span><Icon name="medication" /> Medicines</span>
        <textarea id="consultation-medicines" rows={5} maxLength={8000}
          value={medicines} onChange={(event) => setMedicines(event.target.value)}
          placeholder="Enter medicine name and your directions" />
      </label>
      <div className="consultation-actions">
        <button type="submit" className="btn btn-primary" disabled={!dirty || saving}>
          {saving ? 'Saving…' : 'Save consultation'}
        </button>
        <span className="muted small" role="status">
          {saving ? 'Saving changes' : dirty ? 'Unsaved changes' : saved ? 'Saved' : ''}
        </span>
      </div>
      {error && <p className="alert alert-error" role="alert">{error}</p>}
    </form>
  );
}

function SummaryBody({ visit }: { visit: VisitDetail }) {
  if (visit.summary) {
    return (
      <>
        <p className="document-notice"><Icon name="activity" /> AI-generated. Verify details against patient responses and original documents.</p>
        {visit.summary.warnings.length > 0 && (
          <div className="alert alert-warn">
            <strong>Values to verify ({visit.summary.warnings.length})</strong>
            <ul>{visit.summary.warnings.map((warning, index) => <li key={index}>{warning}</li>)}</ul>
          </div>
        )}
        <div className="summary-sections">
          {visit.summary.sections.map(({ title, body }, index) => (
            <section className="summary-section" key={index}>
              <h2>{title}</h2>
              <Markdown text={body} />
            </section>
          ))}
        </div>
        {visit.summary.sections.length === 0 && <p className="muted">No summary sections are available.</p>}
      </>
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
      <section className="response-section">
        <h2>Visit description</h2>
        {visit.intakeSourceVisitId != null && <p className="muted small">Reused from visit #{visit.intakeSourceVisitId}</p>}
        {visit.transcript ? <blockquote className="quote">{visit.transcript}</blockquote>
          : <p className="muted">No description is available.</p>}
        {descriptionEdit && <>
          <h3>Patient correction</h3>
          <blockquote className="quote quote-edit">{descriptionEdit}</blockquote>
        </>}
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

  return <section className="response-section">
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

      <div className="reports-grid">
        {shown.map((r) => (
          <article key={r.id} className="report-document">
            <button type="button" className="report-card" onClick={() => setOpen(r)} title="Open original document">
              <ReportThumbnail id={r.id} contentType={r.contentType} name={r.originalFilename} />
              <span className="meta">
                <strong>{r.originalFilename}</strong>
                <span className="muted">{[label(r.reportType), r.reportDate].filter(Boolean).join(' · ')}</span>
                <ConfidenceBadge report={r} />
              </span>
            </button>
            <details>
              <summary>Extracted text</summary>
              <pre>{r.extractedText ?? r.extractionError ?? 'Not read yet.'}</pre>
            </details>
          </article>
        ))}
      </div>
      {shown.length === 0 && <p className="muted">No reports match.</p>}

      {open && <ReportViewer report={open} onClose={() => setOpen(null)} />}
    </>
  );
}

function ConfidenceBadge({ report }: { report: ReportDetail }) {
  if (report.extractionStatus === 'FAILED') return <span className="badge badge-bad">Could not read</span>;
  if (report.extractionStatus === 'PENDING') return <span className="badge badge-wait">Reading…</span>;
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
  return <dl className="consultation-questions">{pairs.map(pair => (
    <div key={pair.id}>
      <dt>{pair.clarification && <span className="muted small">Intake clarification</span>}{pair.question}</dt>
      <dd>{pair.answer ?? 'Awaiting answer'}</dd>
      {pair.correction != null && <dd className="answer-correction"><strong>Patient correction</strong>{pair.correction}</dd>}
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
