import { useEffect, useMemo, useState } from 'react';
import { Link, useLocation, useParams } from 'react-router-dom';
import { api } from '../api';
import Icon from '../components/Icon';
import Markdown from '../components/Markdown';
import { ReportThumbnail, ReportViewer } from '../components/ReportFile';
import StatusBadge from '../components/StatusBadge';
import { summarySections } from '../summarySections';
import { formatDateTime, initials, patientLine, titleCase } from '../format';
import type { AgentLog, CaseEntryType, ReportDetail, VisitDetail } from '../types';

type Tab = 'reports' | 'qa' | 'words' | 'trace';

export default function VisitPage() {
  const visitId = Number(useParams().id);
  return <VisitRecord key={visitId} visitId={visitId} />;
}

function VisitRecord({ visitId }: { visitId: number }) {
  const { state } = useLocation();
  const source = typeof state?.from === 'string' ? state.from : '';
  const back = /^\/(?:history(?:\?|$)|patients\/\d+(?:\?|$))/.test(source) ? source : '/';
  const backLabel = back.startsWith('/history') ? 'Visit history' : back.startsWith('/patients') ? 'Patient timeline' : 'Overview';
  const [visit, setVisit] = useState<VisitDetail | null>(null);
  const [logs, setLogs] = useState<AgentLog[] | null>(null);
  const [traceError, setTraceError] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [tab, setTab] = useState<Tab>('reports');

  useEffect(() => {
    let active = true;
    api.visit(visitId).then((value) => { if (active) setVisit(value); })
      .catch((err) => { if (active) setError(err instanceof Error ? err.message : 'Could not load this visit'); });
    api.agentLogs(visitId).then((value) => { if (active) setLogs(value); })
      .catch((err) => { if (active) setTraceError(err instanceof Error ? err.message : 'Could not load the AI trace'); });
    return () => { active = false; };
  }, [visitId]);

  if (error) return <><Link to={back} className="back-link"><Icon name="back" /> {backLabel}</Link><div className="alert alert-error" role="alert">{error}</div></>;
  if (!visit) return <p className="muted">Loading visit…</p>;

  const p = visit.patient;
  return (
    <>
      <Link to={back} className="back-link"><Icon name="back" /> {backLabel}</Link>
      <div className="card visit-head">
        <div className="row gap"><span className="avatar avatar-large">{initials(p.fullName)}</span><div>
          <h1>{p.fullName ?? `Patient #${p.id}`}</h1>
          <p className="muted page-intro">
            {[patientLine(p.age, p.gender), p.place].filter(Boolean).join(' · ')}
          </p>
        </div></div>
        <div className="visit-meta">
          <StatusBadge status={visit.status} />
          <p className="muted small">Visit #{visit.visitId} · {formatDateTime(visit.createdAt)}</p>
          {backLabel !== 'Patient timeline' && <Link className="small" to={`/patients/${p.id}`}>View patient timeline</Link>}
        </div>
      </div>

      <div className="consultation-page">
        {/* LEFT: the final summary */}
        <section className="summary-col" aria-label="Summary">
          <div className="summary-heading">
            <h2>Pre-visit summary</h2>
            <p className="muted small">AI-generated. Verify against the original reports.</p>
          </div>
          {visit.warnings.length > 0 && (
            <div className="alert alert-warn">
              <strong>Values to check ({visit.warnings.length})</strong>
              <ul>{visit.warnings.map((w) => <li key={w}>{w}</li>)}</ul>
            </div>
          )}
          <SummaryBody visit={visit} />
        </section>

        {/* RIGHT: the originals and the AI trace */}
        <section className="card visit-evidence" aria-label="Supporting evidence">
          <div className="panel-heading"><h2>Supporting evidence</h2></div>
          <div className="tabs" role="group" aria-label="Evidence views">
            <TabButton id="reports" tab={tab} setTab={setTab} label={`Reports (${visit.reports.length})`} />
            <TabButton id="qa" tab={tab} setTab={setTab} label="Intake & follow-up" />
            <TabButton id="words" tab={tab} setTab={setTab} label="Patient's words" />
            <TabButton id="trace" tab={tab} setTab={setTab} label="AI trace" />
          </div>
          <div className="tab-body">
            {tab === 'reports' && <ReportsTab reports={visit.reports} />}
            {tab === 'qa' && <QaTab visit={visit} />}
            {tab === 'words' && <WordsTab visit={visit} />}
            {tab === 'trace' && (traceError ? <div className="alert alert-error" role="alert">{traceError}</div>
              : logs ? <TraceTab logs={logs} /> : <p className="muted" role="status">Loading AI trace…</p>)}
          </div>
        </section>
      </div>
    </>
  );
}

function ConsultationCards({ visit, text }: { visit: VisitDetail; text: string }) {
  const sections = summarySections(text);
  const groups = [
    { key: 'symptoms', title: 'Symptoms', match: /symptoms|present illness|key findings/i },
    { key: 'problem', title: 'Main problem', match: /main problem|chief complaint|main complaint/i },
    { key: 'medication', title: 'Current medication', match: /medication|medicines/i },
    { key: 'labs', title: 'Lab reports', match: /report summary|report findings|lab reports/i },
    { key: 'history', title: 'Health history', match: /health history|past history|allergies/i },
  ];
  const remaining = sections.filter(section => !groups.some(group => group.match.test(section.title)));
  const savedHistory = visit.caseLog.some(entry => entry.type === "PATIENT_PROFILE") ? [
    ['Long-term conditions', visit.patient.knownConditions],
    ['Medical history', visit.patient.medicalHistory],
    ['Family health history', visit.patient.familyHistory],
    ['Other health information', visit.patient.otherHealthInfo],
  ].filter(([, value]) => value?.trim()) : [];

  return <div className="consultation-cards">
    {groups.map(({ key, title, match }) => {
      const content = sections.filter(section => match.test(section.title)).map(section => section.body).filter(Boolean).join('\n\n')
        || (key === 'problem' ? visit.chiefComplaint : null);
      const hasSavedHistory = key === 'history' && savedHistory.length > 0;
      return <section className={"summary-card consultation-" + key} key={key}>
        <h3>{title}</h3>
        {hasSavedHistory && <dl className="profile-history">{savedHistory.map(([label, value]) => (
          <div key={label}><dt>{label}</dt><dd>{value}</dd></div>
        ))}</dl>}
        {content && !(hasSavedHistory && /^not reported\.?$/i.test(content.trim())) ? <Markdown text={content} />
          : !hasSavedHistory && <p className="muted">Not reported</p>}
      </section>;
    })}
    <section className="summary-card consultation-follow-up"><h3>Follow-up questions and answers</h3>
      <QaTab visit={visit} followUpOnly />
    </section>
    {remaining.length > 0 && <details className="consultation-extra"><summary>Additional summary details</summary>
      {remaining.map((section, index) => <div key={index}><strong>{section.title}</strong><Markdown text={section.body} /></div>)}
    </details>}
  </div>;
}

function SummaryBody({ visit }: { visit: VisitDetail }) {
  const complete = latest(visit, 'UPDATED_SUMMARY');
  if (visit.finalSummary) {
    return (
      <>
        <ConsultationCards visit={visit} text={visit.finalSummary} />
        {complete && (
          <details>
            <summary>How this summary was built</summary>
            <div className="small">
              <p className="muted">
                1. The Summary Agent summarised what the patient said and the reports. 2. The Follow-up Agent used
                that summary to ask its questions. 3. The Summary Agent added every answer (below). 4. The Formatter
                Agent filled the consultation cards.
              </p>
              <Markdown text={complete} />
            </div>
          </details>
        )}
      </>
    );
  }
  if (visit.status === 'REVIEW') {
    return (
      <p className="muted">
        The patient has answered the questions and is checking everything before submitting it. The summary is
        written when they press Submit.
      </p>
    );
  }
  if (visit.status === 'FAILED') {
    return <div className="alert alert-error">The AI could not complete this summary: {visit.failureReason}</div>;
  }
  return (
    <p className="muted">
      The summary is not ready yet. The patient has answered {visit.questionsAsked} of up to {visit.maxQuestions}{' '}
      follow-up questions. The original reports and answers so far are on the right.
    </p>
  );
}

function TabButton({ id, tab, setTab, label }: { id: Tab; tab: Tab; setTab: (t: Tab) => void; label: string }) {
  return (
    <button type="button" aria-pressed={tab === id} className={tab === id ? 'on' : ''} onClick={() => setTab(id)}>
      {label}
    </button>
  );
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
      <div className="row gap">
        <input placeholder="Search by name, date or test…" value={search} onChange={(e) => setSearch(e.target.value)}
               style={{ flex: 1 }} aria-label="Search reports" />
        <select value={type} onChange={(e) => setType(e.target.value)} aria-label="Report type">
          <option value="">All types</option>
          {types.map((t) => <option key={t} value={t}>{label(t)}</option>)}
        </select>
      </div>

      <div className="reports-grid">
        {shown.map((r) => (
          <button key={r.id} className="report-card" onClick={() => setOpen(r)} title="Open full size">
            <ReportThumbnail id={r.id} contentType={r.contentType} name={r.originalFilename} />
            <div className="meta">
              <strong>{label(r.reportType) || 'Report'}</strong>
              <span className="muted">{r.reportDate ?? 'No date'}</span>
              <ConfidenceBadge report={r} />
            </div>
          </button>
        ))}
      </div>
      {shown.length === 0 && <p className="muted">No reports match.</p>}

      {shown.map((r) => (
        <details key={r.id}>
          <summary>What the AI read from “{r.originalFilename}”</summary>
          <pre>{r.extractedText ?? r.extractionError ?? 'Not read yet.'}</pre>
        </details>
      ))}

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

function QaTab({ visit, followUpOnly = false }: { visit: VisitDetail; followUpOnly?: boolean }) {
  const pairs: { id: number; question: string; answer?: string; clarification: boolean }[] = [];
  for (const entry of visit.caseLog) {
    if (entry.type === 'QUESTION' || entry.type === 'CLARIFICATION_QUESTION') {
      pairs.push({ id: entry.sequenceNo, question: entry.content, clarification: entry.type === 'CLARIFICATION_QUESTION' });
    } else if (entry.type === 'ANSWER' && pairs.length) {
      pairs[pairs.length - 1].answer = entry.content;
    } else if (entry.type === 'ANSWER_EDIT') {
      const match = /^Q(\d+):\s?([\s\S]*)$/.exec(entry.content);
      const pair = match && pairs[Number(match[1]) - 1];
      if (pair) pair.answer = match[2];
    }
  }
  const visible = followUpOnly ? pairs.filter(pair => !pair.clarification) : pairs;
  if (!visible.length) return <p className="muted">{followUpOnly ? "No follow-up questions were asked." : "No questions were asked."}</p>;
  return <dl className="consultation-questions">{visible.map(pair => <div key={pair.id}>
    <dt>{!followUpOnly && pair.clarification && <span className="muted small">Intake clarification</span>}{pair.question}</dt>
    <dd>{pair.answer ?? "Awaiting answer"}</dd>
  </div>)}</dl>;
}

function WordsTab({ visit }: { visit: VisitDetail }) {
  const edit = latest(visit, 'DESCRIPTION_EDIT');
  if (!visit.transcript) return <p className="muted">No transcript.</p>;
  return (
    <>
      <p className="muted small">Exactly what the patient said when describing the problem (speech converted to text).</p>
      <blockquote className="quote" style={{ margin: 0 }}>{visit.transcript}</blockquote>
      {edit && (
        <>
          <p className="muted small">The patient changed it on the review page to:</p>
          <blockquote className="quote quote-edit" style={{ margin: 0 }}>{edit}</blockquote>
        </>
      )}
    </>
  );
}

function latest(visit: VisitDetail, type: CaseEntryType): string | null {
  const found = visit.caseLog.filter((e) => e.type === type);
  return found.length ? found[found.length - 1].content : null;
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
