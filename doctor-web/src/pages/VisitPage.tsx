import { useEffect, useMemo, useRef, useState, useSyncExternalStore, type FormEvent } from 'react';
import { Link, useBlocker, useLocation, useNavigate, useOutletContext, useParams } from 'react-router-dom';
import { api } from '../api';
import BriefMarkdown from '../components/BriefMarkdown';
import Icon, { type IconName } from '../components/Icon';
import Markdown from '../components/Markdown';
import { ReportThumbnail, ReportViewer } from '../components/ReportFile';
import StatusBadge from '../components/StatusBadge';
import VisitOverview from '../components/VisitOverview';
import VisitTimeline from '../components/VisitTimeline';
import { formatDateTime, initials, patientLine, titleCase } from '../format';
import { latest, patientAnswers } from '../patientResponses';
import type { AgentLog, Consultation, HealthProfile, ReportDetail, VisitDetail } from '../types';
import { briefSections, chiefConcern, glanceLines } from '../visitBrief';
import { nextWaitingVisit } from '../visitRecords';

const visitViews = [
  { id: 'overview', label: 'Symptom map', icon: 'body', search: '?view=overview' },
  { id: 'brief', label: 'Full brief', icon: 'file', search: '?view=brief' },
  { id: 'reports', label: 'Reports', icon: 'file', search: '?view=reports' },
  { id: 'responses', label: 'Patient responses', icon: 'message', search: '?view=responses' },
  { id: 'timeline', label: 'Timeline', icon: 'history', search: '?view=timeline' },
] as const;
const reviewRailQuery = '(min-width: 1024px) and (min-height: 650px)';
const wideReview = () => window.matchMedia(reviewRailQuery).matches;
function subscribeToReviewWidth(notify: () => void) {
  const media = window.matchMedia(reviewRailQuery);
  media.addEventListener('change', notify);
  return () => media.removeEventListener('change', notify);
}

export default function VisitPage() {
  const visitId = Number(useParams().id);
  return <VisitRecord key={visitId} visitId={visitId} />;
}

function VisitRecord({ visitId }: { visitId: number }) {
  const location = useLocation();
  const navigate = useNavigate();
  const requestedView = new URLSearchParams(location.search).get('view');
  const activeView = location.hash === '#attached-documents' ? 'reports'
    : visitViews.find(({ id }) => id === requestedView)?.id ?? 'brief';
  const source = typeof location.state?.from === 'string' ? location.state.from : '';
  const back = /^\/(?:history(?:\?|$)|patients\/\d+(?:\?|$))/.test(source) ? source : '/';
  const backLabel = back.startsWith('/history') ? 'Visit history' : back.startsWith('/patients') ? 'Patient timeline' : 'Today’s queue';
  const [visit, setVisit] = useState<VisitDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loadAttempt, setLoadAttempt] = useState(0);
  const [retrying, setRetrying] = useState(false);
  const [retryError, setRetryError] = useState<string | null>(null);
  const [traceOpen, setTraceOpen] = useState(false);
  const [traceRevision, setTraceRevision] = useState(0);
  const [openReport, setOpenReport] = useState<ReportDetail | null>(null);
  const [savingSeen, setSavingSeen] = useState(false);
  const [seenError, setSeenError] = useState<string | null>(null);
  const [checkingQueue, setCheckingQueue] = useState(false);
  const [queueMessage, setQueueMessage] = useState<string | null>(null);
  const inlineReport = useSyncExternalStore(subscribeToReviewWidth, wideReview);
  const hasVisit = visit != null;
  const status = visit?.status;
  const tabs = useRef<HTMLElement>(null);

  useEffect(() => {
    const strip = tabs.current;
    const target = strip?.querySelector('[aria-current="page"]');
    if (!strip || !target) return;
    const bounds = strip.getBoundingClientRect();
    const item = target.getBoundingClientRect();
    if (item.left < bounds.left) strip.scrollLeft += item.left - bounds.left - 8;
    else if (item.right > bounds.right) strip.scrollLeft += item.right - bounds.right + 8;
  }, [hasVisit, activeView]);

  useEffect(() => {
    let active = true;
    setError(null);
    api.visit(visitId).then((value) => { if (active) setVisit(value); })
      .catch((err) => { if (active) setError(err instanceof Error ? err.message : 'Could not load this visit'); });
    return () => { active = false; };
  }, [visitId, loadAttempt]);

  useEffect(() => {
    if (status !== 'FORMATTING' || retrying || savingSeen) return;
    let active = true;
    let inFlight = false;
    const timer = window.setInterval(async () => {
      if (inFlight) return;
      inFlight = true;
      try {
        const updated = await api.visit(visitId);
        if (active) setVisit(updated);
      } catch {
        // Keep the current record visible. The next poll retries the request.
      } finally {
        inFlight = false;
      }
    }, 5000);
    return () => { active = false; window.clearInterval(timer); };
  }, [status, retrying, savingSeen, visitId]);

  useEffect(() => {
    if (!hasVisit || !location.hash) return;
    const id = location.hash.slice(1);
    if ((activeView === 'brief' && id.startsWith('brief-')) ||
        (activeView === 'reports' && id === 'attached-documents') ||
        (activeView === 'responses' && id.startsWith('answer-'))) {
      const source = document.getElementById(id);
      source?.focus({ preventScroll: true });
      source?.scrollIntoView({ block: 'start' });
    }
  }, [hasVisit, activeView, location.hash, location.key]);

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
  if (error) return <>{backLink}<div className="alert alert-error" role="alert">{error}{' '}
    <button type="button" className="btn" onClick={() => setLoadAttempt((attempt) => attempt + 1)}>Try again</button></div></>;
  if (!visit) return <>{backLink}<p className="muted" role="status">Loading visit…</p></>;

  async function updateSeen(seen: boolean) {
    setSavingSeen(true);
    setSeenError(null);
    try {
      const { seenAt } = await api.setConsultationSeen(visitId, seen);
      setVisit((current) => current && { ...current, seenAt });
      return true;
    } catch (err) {
      setSeenError(err instanceof Error ? err.message : 'Could not update consultation status.');
      return false;
    } finally {
      setSavingSeen(false);
    }
  }

  async function openNextVisit() {
    setCheckingQueue(true);
    setQueueMessage(null);
    try {
      const next = nextWaitingVisit(await api.queue({}), visitId);
      if (next) navigate(`/visits/${next.visitId}?view=overview`, { state: { from: '/' } });
      else setQueueMessage('No other patients are waiting today.');
    } catch (err) {
      setQueueMessage(err instanceof Error ? err.message : 'Could not check the queue.');
    } finally {
      setCheckingQueue(false);
    }
  }

  const patient = visit.patient;
  const demographics = [patientLine(patient.age, patient.gender), patient.place].filter(Boolean).join(' · ');
  const chief = chiefConcern(visit);
  const assessment = activeView === 'overview';
  const patientPath = '/patients/' + patient.id;
  const patientTimeline = <div className="visit-patient-links">
    {backLabel !== 'Patient timeline' && <Link className="small" to={patientPath}>Patient timeline</Link>}
    <Link className="small" to={`${patientPath}?compare=1&later=${visitId}`}>Compare visits</Link>
  </div>;
  const patientIdentity = (
    <div className="visit-identity">
      <span className="avatar avatar-large" aria-hidden="true">{initials(patient.fullName)}</span>
      <div>
        <h1>{patient.fullName ?? 'Patient #' + patient.id}</h1>
        {demographics && <p className="muted">{demographics}</p>}
      </div>
    </div>
  );
  const warningLink = { pathname: location.pathname, search: '?view=brief', hash: '#brief-warnings' };
  const warningCount = visit.summary?.warnings.length ?? 0;
  const retryAction = visit.canRetry && (
      <button type="button" className="btn btn-primary retry-summary" disabled={retrying || savingSeen} onClick={retrySummary}>
        <Icon name="refresh" />{retrying ? 'Retrying summary…' : 'Retry summary'}
      </button>
  );
  const consultationStatus = <div className="visit-consultation-status">
    <span className={visit.seenAt ? 'badge badge-ok' : 'badge badge-wait'} title={visit.seenAt ? formatDateTime(visit.seenAt) : undefined}>
      {visit.seenAt ? 'Seen' : 'Awaiting consultation'}
    </span>
    <button className="btn" type="button" disabled={savingSeen || retrying} onClick={() => updateSeen(!visit.seenAt)}>
      {savingSeen ? 'Updating…' : visit.seenAt ? 'Undo seen' : 'Mark as seen'}
    </button>
  </div>;
  const jumpToNotes = <button type="button" className="btn jump-to-notes" onClick={() => {
    const notes = document.getElementById('consultation-notes');
    notes?.focus({ preventScroll: true });
    notes?.scrollIntoView({ block: 'start' });
  }}>Jump to notes</button>;
  const reportIndex = openReport ? visit.reports.findIndex(({ id }) => id === openReport.id) : -1;
  const reportNavigation = reportIndex >= 0 && visit.reports.length > 1 ? {
    position: reportIndex + 1, total: visit.reports.length,
    previous: reportIndex > 0 ? () => setOpenReport(visit.reports[reportIndex - 1]) : undefined,
    next: reportIndex < visit.reports.length - 1 ? () => setOpenReport(visit.reports[reportIndex + 1]) : undefined,
  } : undefined;

  return (
    <>
      {backLink}
      <header className="card visit-head">
        <div className="visit-header-identity">
          {patientIdentity}
          <p className="muted small visit-reference">Visit #{visit.visitId} · Submitted {formatDateTime(visit.submittedAt)}</p>
        </div>
        <div className="visit-header-actions">
          <div className="assessment-status"><span className="muted small">Intake</span> <StatusBadge status={visit.status} /></div>
          {consultationStatus}
          {retryAction}
        </div>
        <div className="visit-header-links">
          {patientTimeline}
          {warningCount > 0 && activeView !== 'brief' &&
            <Link className="glance-warning" to={warningLink} state={location.state}>
              <Icon name="alert" /> {warningCount} {warningCount === 1 ? 'item' : 'items'} to verify
            </Link>}
          {jumpToNotes}
        </div>
        {(retryError || seenError) && <p className="alert alert-error visit-header-error" role="alert">{retryError || seenError}</p>}
      </header>

      <div className="visit-workspace">
        <section className={`visit-document card${assessment ? ' assessment-sheet' : ''}`} aria-label="Visit record">
          <nav ref={tabs} className="document-tabs" aria-label="Visit record views">
            {visitViews.map(({ id, label, icon, search }) => (
              <Link key={id} to={{ pathname: location.pathname, search }} state={location.state}
                aria-current={id === activeView ? 'page' : undefined}><Icon name={icon} /> {label}
                {id === 'reports' && <span className="document-tab-count">{visit.reports.length}</span>}</Link>
            ))}
          </nav>
          {assessment && (
            <GlanceView visit={visit} chief={chief} />
          )}
          {activeView === 'brief' && (
            <div className="document-body visit-text-view"><SummaryBody visit={visit} chief={chief}
              onOpenReport={setOpenReport} /></div>
          )}
          {activeView === 'timeline' && (
            <div className="document-body visit-text-view"><VisitTimeline visit={visit} /></div>
          )}
          {activeView === 'responses' && (
            <div className="document-body visit-text-view"><PatientResponses key={location.hash} visit={visit} /></div>
          )}
          {activeView === 'reports' && (
            <div className="document-body visit-text-view">
              <h2 id="attached-documents" tabIndex={-1}>Attached reports</h2>
              <ReportsTab reports={visit.reports} onOpenReport={setOpenReport} />
            </div>
          )}
        </section>
        <div className="visit-review-rail" aria-label="Consultation workspace">
          {openReport && inlineReport && <ReportViewer report={openReport} inline navigation={reportNavigation} onClose={() => setOpenReport(null)} />}
          <ConsultationForm visitId={visitId} initial={visit.consultation} seen={!!visit.seenAt}
            busy={savingSeen || retrying} onFinish={() => updateSeen(true)} onNext={openNextVisit}
            checkingQueue={checkingQueue} queueMessage={queueMessage} />
        </div>
        <details className="card visit-trace" onToggle={(event) => setTraceOpen(event.currentTarget.open)}>
          <summary><Icon name="activity" /> AI activity</summary>
          {traceOpen && <VisitTrace key={traceRevision} visitId={visitId} />}
        </details>
      </div>
      {openReport && !inlineReport && <ReportViewer report={openReport} navigation={reportNavigation} onClose={() => setOpenReport(null)} />}
    </>
  );
}

function GlanceView({ visit, chief }: {
  visit: VisitDetail;
  chief: ReturnType<typeof chiefConcern>;
}) {
  const sections = visit.summary ? briefSections(visit.summary, chief?.text) : [];
  const chiefLine = chief && glanceLines(chief.text, 1, 150)[0];
  const symptoms = [...new Set(sections.filter(({ group }) => group === 1)
    .flatMap(({ body }) => glanceLines(body, 6, 120)))].sort((a, b) => symptomPriority(a) - symptomPriority(b)).slice(0, 2);
  const context = [2, 6, 3, 4].flatMap((group) => {
    const section = sections.find((item) => item.group === group);
    if (!section) return [];
    const [text] = glanceLines(section.body, 1, 85);
    return text ? [{ heading: section.heading, text, group }] : [];
  }).slice(0, 3);

  return <VisitOverview visit={visit} chief={chief} overview={
    <>
      <section className="glance-chief" aria-labelledby="glance-chief-title">
        <h2 id="glance-chief-title"><Icon name="activity" /> Chief complaint</h2>
        {chiefLine ? <Markdown text={chiefLine} /> :
          <p className="muted">{chief ? 'Recorded in the full brief.' : 'No chief complaint recorded.'}</p>}
        {chief?.source !== 'Chief complaint' && chiefLine && <small className="muted">From the AI summary</small>}
      </section>
      {symptoms.length > 0 && (
        <details className="glance-symptoms map-support">
          <summary>Symptom notes</summary>
          <ul>{symptoms.map((line) => <li key={line}><Markdown text={line} /></li>)}</ul>
        </details>
      )}
      {!visit.summary && <SummaryStatus visit={visit} />}
    </>
  } context={context.length > 0 && (
    <section className="glance-context" aria-label="Clinical context">
      <dl>{context.map(({ heading, text, group }) => (
        <div key={group}>
          <dt><Icon name={briefIcons[group] ?? 'file'} /> {heading}</dt>
          <dd><Markdown text={text} /></dd>
        </div>
      ))}</dl>
    </section>
  )} />;
}

function symptomPriority(statement: string): number {
  const label = statement.replace(/\*\*/g, '');
  if (/^(?:onset|duration|timeline)\b/i.test(label)) return 0;
  if (/^(?:associated symptoms?|symptoms?)\b/i.test(label)) return 1;
  return 2;
}

function ConsultationForm({ visitId, initial, seen, busy, onFinish, onNext, checkingQueue, queueMessage }: {
  visitId: number;
  initial: Consultation | null;
  seen: boolean;
  busy: boolean;
  onFinish: () => Promise<boolean>;
  onNext: () => void;
  checkingQueue: boolean;
  queueMessage: string | null;
}) {
  const [saved, setSaved] = useState(initial);
  const [insights, setInsights] = useState(initial?.insights ?? '');
  const [medicines, setMedicines] = useState(initial?.medicines ?? '');
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const dirty = insights !== (saved?.insights ?? '') || medicines !== (saved?.medicines ?? '');
  const setHasUnsavedNotes = useOutletContext<(unsaved: boolean) => void>();
  const blocker = useBlocker(({ currentLocation, nextLocation }) =>
    (dirty || saving) && currentLocation.pathname !== nextLocation.pathname);

  useEffect(() => {
    setHasUnsavedNotes(dirty || saving);
    return () => setHasUnsavedNotes(false);
  }, [dirty, saving, setHasUnsavedNotes]);

  useEffect(() => {
    if (blocker.state !== 'blocked') return;
    if (window.confirm('Leave this visit and discard your unsaved consultation changes?')) blocker.proceed();
    else blocker.reset();
  }, [blocker]);

  useEffect(() => {
    if (!dirty && !saving) return;
    function preserveNotes(event: BeforeUnloadEvent) {
      event.preventDefault();
      event.returnValue = '';
    }
    window.addEventListener('beforeunload', preserveNotes);
    return () => window.removeEventListener('beforeunload', preserveNotes);
  }, [dirty, saving]);

  async function save(finish: boolean) {
    if (saving || busy || (!dirty && !finish)) return;
    setSaving(true);
    setError(null);
    try {
      if (dirty) setSaved(await api.saveConsultation(visitId, insights, medicines));
      if (finish && !await onFinish()) setError('The visit was not marked as seen. You can try again.');
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not save the consultation.');
    } finally {
      setSaving(false);
    }
  }

  return (
    <form className="card consultation-form" onSubmit={(event: FormEvent<HTMLFormElement>) => {
      event.preventDefault();
      void save(false);
    }} aria-labelledby="consultation-notes">
      <h2 id="consultation-notes" tabIndex={-1}>Consultation notes</h2>
      <label htmlFor="consultation-insights"><span><Icon name="file" /> Clinical insights</span>
        <textarea id="consultation-insights" rows={5} maxLength={8000} disabled={saving}
          value={insights} onChange={(event) => setInsights(event.target.value)}
          placeholder="Document your observations and assessment" />
      </label>
      <label htmlFor="consultation-medicines"><span><Icon name="medication" /> Medicines</span>
        <textarea id="consultation-medicines" rows={5} maxLength={8000} disabled={saving}
          value={medicines} onChange={(event) => setMedicines(event.target.value)}
          placeholder="Enter medicine name and your directions" />
      </label>
      <div className="consultation-actions">
        <button type="submit" className={seen ? 'btn btn-primary' : 'btn'} disabled={!dirty || saving || busy}>
          {saving ? 'Saving…' : 'Save consultation'}
        </button>
        <span className="muted small" role="status">
          {saving ? 'Saving changes' : dirty ? 'Unsaved changes' : saved ? `Saved at ${formatDateTime(saved.savedAt)}` : ''}
        </span>
      </div>
      {!seen && (dirty || saved) && <button type="button" className="btn btn-primary consultation-finish"
        disabled={saving || busy} onClick={() => save(true)}><Icon name="check" /> {dirty ? 'Save and mark as seen' : 'Mark as seen'}</button>}
      {seen && <div className="consultation-handoff">
        <button type="button" className="btn" disabled={checkingQueue || saving || dirty || busy} onClick={onNext}>
          {checkingQueue ? 'Checking queue…' : 'Open next waiting visit'} <Icon name="arrow" />
        </button>
        {queueMessage && <p className="muted small" role="status">{queueMessage} <Link to="/">Back to queue</Link></p>}
      </div>}
      {error && <p className="alert alert-error" role="alert">{error}</p>}
    </form>
  );
}

function SummaryBody({ visit, chief, onOpenReport }: {
  visit: VisitDetail;
  chief: ReturnType<typeof chiefConcern>;
  onOpenReport: (report: ReportDetail) => void;
}) {
  const location = useLocation();
  const sections = visit.summary ? briefSections(visit.summary, chief?.text) : [];
  const findings = sections.filter(({ group }) => group === 3);
  const ordered = [...findings, ...sections.filter(({ group }) => group !== 3)];
  const jumpSections = ordered.filter(({ heading }, i) => ordered.findIndex((section) => section.heading === heading) === i);
  const warnings = visit.summary?.warnings ?? [];
  const chiefSection = chief && <BriefSection visit={visit} id="brief-chief" heading="Chief complaint"
    body={chief.text} group={0} onOpenReport={onOpenReport} />;
  return <>
    {visit.summary ? (
      <>
        <div className="brief-heading">
          <h2>Full visit brief</h2>
          <p><Icon name="activity" /> AI-generated. Verify against patient responses and documents.</p>
        </div>
        {(chief || jumpSections.length > 0 || warnings.length > 0) && (
          <nav className="brief-jump-links" aria-label="Full brief sections">
            {warnings.length > 0 && <Link className="brief-warning-link"
              to="?view=brief#brief-warnings" state={location.state} replace>
              <Icon name="alert" /> {warnings.length} to verify
            </Link>}
            <div className="brief-section-links">
              {chief && <Link to="?view=brief#brief-chief" state={location.state} replace>Chief complaint</Link>}
              {jumpSections.map(({ heading, index }) => <Link key={index}
                to={`?view=brief#brief-section-${index}`} state={location.state} replace>{heading}</Link>)}
            </div>
          </nav>
        )}
        {chiefSection}
        {warnings.length > 0 && (
          <div className="alert alert-warn" id="brief-warnings" tabIndex={-1}>
            <strong>Values to verify ({warnings.length})</strong>
            <ul>{warnings.map((warning, index) => <li key={index}>{warning}</li>)}</ul>
          </div>
        )}
        {ordered.map(({ heading, body, group, index }) =>
          <BriefSection key={index} id={`brief-section-${index}`} visit={visit} heading={heading}
            body={body} group={group} onOpenReport={onOpenReport} />)}
        {visit.summary.sections.length === 0 && <p className="muted">No summary sections are available.</p>}
      </>
    ) : <>
      {chiefSection}
      <SummaryStatus visit={visit} />
    </>}
  </>;
}

function SummaryStatus({ visit }: { visit: VisitDetail }) {
  if (visit.status === 'FAILED') {
    return <p className="alert alert-error">{visit.failureReason ?? 'The AI could not complete the summary.'}</p>;
  }
  return <p className="muted">{visit.status === 'READY'
    ? 'No summary was saved for this visit.'
    : visit.status === 'REVIEW'
      ? 'The summary will be available after the patient submits their review.'
      : 'The pre-visit summary is still being prepared.'}</p>;
}

const briefIcons: Record<number, IconName> = { 1: 'activity', 2: 'medication', 3: 'file', 4: 'history', 5: 'message', 6: 'alert' };

function BriefSection({ visit, id, heading, body, group, onOpenReport }: {
  visit: VisitDetail;
  id: string;
  heading: string;
  body: string;
  group: number;
  onOpenReport: (report: ReportDetail) => void;
}) {
  return (
    <section className={`brief-section ${group === 1 ? 'brief-section-symptoms' : ''}`}>
      <h3 id={id} tabIndex={-1}><Icon name={briefIcons[group] ?? 'file'} /> {heading}</h3>
      <BriefMarkdown text={body} visit={visit} onOpenReport={onOpenReport} />
    </section>
  );
}

function PatientResponses({ visit }: { visit: VisitDetail }) {
  const location = useLocation();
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
      <SharedHealthHistory visit={visit} />
      {visit.reports.length > 0 && <Link className="btn" state={location.state} to="?view=reports">
        <Icon name="file" /> View attached reports ({visit.reports.length})
      </Link>}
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

function ReportsTab({ reports, onOpenReport }: { reports: ReportDetail[]; onOpenReport: (report: ReportDetail) => void }) {
  const [search, setSearch] = useState('');
  const [type, setType] = useState('');
  const [reading, setReading] = useState('');

  const types = useMemo(() => [...new Set(reports.map((r) => r.reportType).filter(Boolean))] as string[], [reports]);
  const shown = reports.filter((r) => {
    const haystack = `${r.originalFilename} ${r.reportType ?? ''} ${r.reportDate ?? ''} ${r.extractedText ?? ''}`;
    const needsReview = r.extractionStatus === 'FAILED' || r.extractionConfidence === 'LOW';
    return (!type || r.reportType === type) &&
      (!reading || (reading === 'review' ? needsReview : r.extractionStatus === reading)) &&
      haystack.toLowerCase().includes(search.trim().toLowerCase());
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
        <select value={reading} onChange={(event) => setReading(event.target.value)} aria-label="Report reading status">
          <option value="">All reading statuses</option><option value="review">Low confidence or failed</option>
          <option value="PENDING">Reading in progress</option><option value="DONE">Read</option>
        </select>
      </div>
      <div className="report-results">
        <span className="muted small" role="status">{shown.length} of {reports.length} reports</span>
        {(search || type || reading) && <button type="button" className="btn btn-ghost"
          onClick={() => { setSearch(''); setType(''); setReading(''); }}>Clear report filters</button>}
      </div>

      <div className="reports-grid">
        {shown.map((r) => (
          <article key={r.id} className="report-document">
            <button type="button" className="report-card" onClick={() => onOpenReport(r)} title="Open original document">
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

    </>
  );
}

function ConfidenceBadge({ report }: { report: ReportDetail }) {
  if (report.extractionStatus === 'FAILED') return <span className="badge badge-bad">Could not read</span>;
  if (report.extractionStatus === 'PENDING') return <span className="badge badge-wait">Reading…</span>;
  if (!report.extractionConfidence) return <span className="badge badge-neutral">Read</span>;
  const tone = report.extractionConfidence === 'HIGH' ? 'ok' : report.extractionConfidence === 'LOW' ? 'bad' : 'wait';
  return <span className={`badge badge-${tone}`}>{titleCase(report.extractionConfidence)} confidence</span>;
}

function PatientAnswers({ visit }: { visit: VisitDetail }) {
  const [search, setSearch] = useState('');
  const pairs = patientAnswers(visit);
  if (!pairs.length) return <p className="muted">No questions were asked.</p>;
  const shown = pairs.filter(({ question, answer, correction }) =>
    [question, answer, correction].some((text) => text?.toLowerCase().includes(search.trim().toLowerCase())));
  return <><label className="answer-search">Search questions and answers
    <input type="search" value={search} onChange={(event) => setSearch(event.target.value)} />
  </label>
  <p className="muted small" role="status">{shown.length === 0 ? 'No answers match.' : `${shown.length} of ${pairs.length} questions shown`}</p>
  <dl className="consultation-questions">{shown.map(pair => (
    <div key={pair.id} id={`answer-${pair.id}`} tabIndex={-1}>
      <dt>{pair.clarification && <span className="muted small">Intake clarification</span>}{pair.question}</dt>
      <dd>{pair.answer ?? 'Awaiting answer'}</dd>
      {pair.correction != null && <dd className="answer-correction"><strong>Patient correction</strong>{pair.correction}</dd>}
    </div>
  ))}</dl></>;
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
