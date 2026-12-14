import { useId, useRef, useState, type ReactNode } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { formatDate, titleCase } from '../format';
import type { BriefEvidence, BriefFact, ClinicalBrief, ReportDetail } from '../types';
import Icon from './Icon';
import { ReportViewer } from './ReportFile';
import './ClinicalBriefing.css';

const sections = [
  { id: 'problem', label: 'Main problem', jump: 'Problem', icon: 'target' },
  { id: 'symptoms', label: 'Symptoms', jump: 'Symptoms', icon: 'activity' },
  { id: 'medication', label: 'Current medication', jump: 'Medication', icon: 'medication' },
  { id: 'reports', label: 'Lab reports', jump: 'Reports', icon: 'flask' },
  { id: 'history', label: 'Health history', jump: 'History', icon: 'history' },
] as const;
type SectionId = typeof sections[number]['id'];
type ReportGroup = ClinicalBrief['labReports'][number];
type Sourced = { source?: string | null; evidence?: BriefEvidence[] | null };
type RenderEvidence = (fact: Sourced) => ReactNode;
const flags = { high: '↑ High', low: '↓ Low', abnormal: 'Abnormal' };

export function BriefHeader({ id }: { id: string }) {
  return <header className="brief-header">
    <h2 id={id}><span className="brief-document-icon"><Icon name="file" /></span>Clinical summary</h2>
    <span className="brief-verification"><Icon name="alert" /> AI-generated · Verify before use</span>
  </header>;
}

export default function ClinicalBriefing({ briefing, reports }: { briefing: ClinicalBrief; reports: ReportDetail[] }) {
  const [showSources, setShowSources] = useState(false);
  const [openReport, setOpenReport] = useState<ReportDetail | null>(null);
  const targets = useRef(new Map<SectionId, HTMLDetailsElement>());
  const headingId = useId();
  const { mainProblem, symptoms, currentMedication, labReports, healthHistory } = briefing;
  const medicationFacts = [...currentMedication.notes, ...currentMedication.items.flatMap(medicine => medicine.details)];
  const sourced: Sourced[] = [
    mainProblem, ...mainProblem.details, ...symptoms, ...healthHistory, ...medicationFacts, ...currentMedication.items,
  ];
  const hasSources = sourced.some(row => row.source || row.evidence?.length);
  const reviewCounts: Record<SectionId, number> = {
    problem: mainProblem.details.filter(fact => fact.verify).length,
    symptoms: symptoms.filter(fact => fact.verify).length,
    medication: medicationFacts.filter(fact => fact.verify).length,
    reports: labReports.reduce((count, report) =>
      count + Number(Boolean(report.warning)) + report.results.filter(result => result.flag).length, 0),
    history: healthHistory.filter(fact => fact.verify).length,
  };
  const priorities = sections.filter(section => reviewCounts[section.id] > 0);
  const reviewCount = Object.values(reviewCounts).reduce((total, count) => total + count, 0);

  const renderEvidence: RenderEvidence = item => showSources
    ? <Sources item={item} reports={reports} onOpenReport={setOpenReport} /> : null;

  function jumpTo(id: SectionId, firstFlag = false) {
    const target = targets.current.get(id);
    if (!target) return;
    target.open = true;
    const heading = target.querySelector('summary');
    const destination = firstFlag ? target.querySelector<HTMLElement>('[data-brief-review]') ?? heading : heading;
    destination?.focus({ preventScroll: true });
    destination?.scrollIntoView({ block: 'nearest' });
  }

  function section(id: SectionId, body: ReactNode) {
    const item = sections.find(item => item.id === id)!;
    const count = reviewCounts[id];
    return <details open className={`brief-section brief-section-${id}`} ref={node => {
      if (node) targets.current.set(id, node);
      else targets.current.delete(id);
    }}>
      <summary>
        <h3>
          <span className="brief-section-icon"><Icon name={item.icon} /></span>{item.label}
          {count > 0 && <span className="brief-section-count">{count} to review</span>}
          <Icon className="brief-chevron" name="chevron" />
        </h3>
      </summary>
      <div className="brief-section-content">{body}</div>
    </details>;
  }

  return (
    <article className="clinical-brief" aria-labelledby={headingId}>
      <BriefHeader id={headingId} />
      <div className="brief-toolbar">
        <nav aria-label="Jump to a summary section">
          {sections.map(item => <button key={item.id} type="button" onClick={() => jumpTo(item.id)}>
            <Icon name={item.icon} />{item.jump}
          </button>)}
        </nav>
        {hasSources && <button type="button" className="brief-sources" aria-pressed={showSources}
          onClick={() => setShowSources(value => !value)}>
          <Icon name="link" /> {showSources ? 'Hide evidence' : 'Show evidence'}
        </button>}
      </div>

      <div className="brief-layout">
        {section('problem', <div className="brief-problem-content">
          <div className="brief-complaint-block">
            {mainProblem.title ? <p className="brief-complaint">{mainProblem.title}</p>
              : <Empty>No chief complaint documented.</Empty>}
            {renderEvidence(mainProblem)}
          </div>
          {mainProblem.details.length > 0 && <dl className="brief-qualifiers">
            {mainProblem.details.map((fact, index) => (
              <div key={index} className={fact.verify ? 'brief-verify' : undefined} {...reviewTarget(fact.verify)}>
                <dt>{fact.label}</dt>
                <dd>{fact.verify && <Icon name="alert" />}{fact.value}{renderEvidence(fact)}</dd>
              </div>
            ))}
          </dl>}
        </div>)}

        {reviewCount > 0 && <section className="brief-review" aria-labelledby={`${headingId}-review`}>
          <div className="brief-review-title">
            <Icon name="alert" />
            <h3 id={`${headingId}-review`}>{reviewCount} {reviewCount === 1 ? 'item' : 'items'} to review</h3>
          </div>
          <div className="brief-review-links">
            {priorities.map(item => <button type="button" key={item.id} onClick={() => jumpTo(item.id, true)}>
              <span>{item.label}</span><span className="brief-review-number">{reviewCounts[item.id]}</span><Icon name="chevron" />
            </button>)}
          </div>
        </section>}

        {section('symptoms', <Facts rows={symptoms} evidence={renderEvidence} empty="No symptoms documented." />)}
        {section('medication', <>
          {currentMedication.items.length > 0 && <table className="brief-table brief-medication">
            <thead><tr><th scope="col">Medication</th><th scope="col">Frequency</th><th scope="col">Duration</th></tr></thead>
            <tbody>
              {currentMedication.items.map((medicine, index) => <tr key={index}>
                <th scope="row">
                  {medicine.name}
                  {medicine.details.length > 0 && <dl className="brief-medication-details">
                    {medicine.details.map((fact, index) => <div key={index} className={fact.verify ? 'brief-verify' : undefined}
                      {...reviewTarget(fact.verify)}>
                      <dt>{fact.label}</dt><dd>{fact.value}{renderEvidence(fact)}</dd>
                    </div>)}
                  </dl>}
                  {renderEvidence(medicine)}
                </th>
                <td>{medicine.frequency ?? '—'}</td><td>{medicine.duration ?? '—'}</td>
              </tr>)}
            </tbody>
          </table>}
          {(currentMedication.notes.length > 0 || currentMedication.items.length === 0) &&
            <Facts rows={currentMedication.notes} evidence={renderEvidence} empty="No current medication documented." />}
        </>)}
        {section('reports', labReports.length ? labReports.map(group => {
          const report = reports.find(report => report.id === group.reportId);
          const reportType = group.reportType ?? report?.reportType;
          const date = group.date && (/^\d{4}-\d{2}-\d{2}$/.test(group.date)
            ? formatDate(`${group.date}T00:00:00`) : group.date);
          const title = group.labName || (reportType && reportType !== 'OTHER' ? titleCase(reportType) : group.name);
          const metadata = [title !== group.name ? group.name : null, date].filter(Boolean).join(' · ');
          return <article className="brief-report" key={group.reportId} aria-label={group.name}>
            <div className="brief-report-id">
              <div className="brief-report-heading">
                <Icon name="flask" />
                <div>
                  <strong>{title}</strong>
                  {metadata && <small>{metadata}</small>}
                </div>
              </div>
              <div className="brief-report-actions">
                {group.extractionConfidence && <span className="brief-report-confidence">{titleCase(group.extractionConfidence)} extraction confidence</span>}
                {report && <button type="button" onClick={() => setOpenReport(report)} aria-label={`View original ${group.name}`}>
                  View original <Icon name="arrow" />
                </button>}
              </div>
            </div>
            {group.warning && <p className="brief-report-warning" {...reviewTarget(true)}><Icon name="alert" /><span>{group.warning}</span></p>}
            {group.results.length > 0 && <ReportResults group={group} />}
            {group.finding && <div className="brief-finding"><strong>Findings</strong><p>{group.finding}</p></div>}
          </article>;
        }) : <Empty>No laboratory or imaging reports available.</Empty>)}
        {section('history', <Facts rows={healthHistory} evidence={renderEvidence} empty="No health history documented." />)}
      </div>
      {openReport && <ReportViewer report={openReport} onClose={() => setOpenReport(null)} />}
    </article>
  );
}

function reviewTarget(flagged: boolean) {
  return flagged ? { 'data-brief-review': '', tabIndex: -1 } : {};
}

function Sources({ item, reports, onOpenReport }: { item: Sourced; reports: ReportDetail[]; onOpenReport: (report: ReportDetail) => void }) {
  const { pathname, state } = useLocation();
  if (!item.evidence?.length) return item.source ? <small className="brief-source">{item.source}</small> : null;

  return <details className="brief-evidence">
    <summary><Icon name="link" /> {item.evidence.length === 1 ? '1 source' : `${item.evidence.length} sources`}</summary>
    <ul>{item.evidence.map((source, index) => {
      const answer = /^answer:(\d+)$/.exec(source.ref)?.[1];
      const reportId = /^report:(\d+)$/.exec(source.ref)?.[1];
      const report = reportId && reports.find(candidate => candidate.id === Number(reportId));
      const anchor = source.ref === 'description' ? 'description' : source.ref === 'profile' ? 'profile'
        : answer ? `answer-${answer}` : null;
      const label = source.ref === 'description' ? 'Patient description' : source.ref === 'profile' ? 'Shared health history'
        : answer ? `Answer ${answer}` : report ? report.originalFilename : reportId ? `Report #${reportId}` : 'Source';
      return <li key={index}>
        {anchor ? <Link to={{ pathname, search: '?view=responses', hash: `#response-${anchor}` }} state={state}>
          {label}<Icon name="arrow" />
        </Link> : report ? <button type="button" onClick={() => onOpenReport(report)}>{label}<Icon name="arrow" /></button>
          : <strong>{label}</strong>}
        {source.quote && <blockquote>{source.quote}</blockquote>}
      </li>;
    })}</ul>
  </details>;
}

function ReportResults({ group }: { group: ReportGroup }) {
  const [expanded, setExpanded] = useState(false);
  const tableId = useId();
  const { results } = group;
  const flagged = results.filter(result => result.flag);
  const routine = results.filter(result => !result.flag);
  const previewSize = Math.max(0, 4 - flagged.length);
  const hasMore = routine.length > previewSize;
  const rows = !expanded && hasMore ? [...flagged, ...routine.slice(0, previewSize)] : results;
  return <>
    <table id={tableId} className="brief-table brief-results" aria-label={`Results from ${group.name}`}>
      <thead><tr><th scope="col">Test</th><th scope="col">Result</th>
        <th scope="col">Reference range</th><th scope="col">Flag</th></tr></thead>
      <tbody>{rows.map((result, index) => <tr key={index} className={result.flag ? 'brief-result-review' : undefined}
        {...reviewTarget(Boolean(result.flag))}>
        <th scope="row">{result.test}</th>
        <td className="brief-measured">{result.current}</td>
        <td className="brief-reference">{result.range ?? '—'}</td>
        <td>{result.flag ? <span className="brief-flag">{flags[result.flag]}</span> : '—'}</td>
      </tr>)}</tbody>
    </table>
    {hasMore && <button type="button" className="brief-more" aria-expanded={expanded} aria-controls={tableId}
      onClick={() => setExpanded(value => !value)}>
      {expanded ? 'Show fewer results' : `Show all ${results.length} results`}
    </button>}
  </>;
}

function Facts({ rows, evidence, empty }: { rows: BriefFact[]; evidence: RenderEvidence; empty: string }) {
  if (!rows.length) return <Empty>{empty}</Empty>;
  return <dl className="brief-facts">{rows.map((row, index) => <div key={index}
    className={row.verify ? 'brief-fact-review' : undefined} {...reviewTarget(row.verify)}>
    <dt>{row.label}</dt>
    <dd>
      <span className={row.verify ? 'brief-verify' : undefined}>
        {row.verify && <Icon name="alert" />}{row.value}
      </span>
      {evidence(row)}
    </dd>
  </div>)}</dl>;
}

function Empty({ children }: { children: ReactNode }) {
  return <p className="brief-empty">{children}</p>;
}
