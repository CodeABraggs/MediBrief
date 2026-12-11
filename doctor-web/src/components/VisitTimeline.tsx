import { Link, useLocation } from 'react-router-dom';
import { formatDateTime } from '../format';
import { reportedDetails, siteName, symptomSites, type SymptomSite } from '../symptomMap';
import type { CaseEntryType, VisitDetail } from '../types';
import { chiefConcern } from '../visitBrief';
import Icon from './Icon';

const eventLabels: Partial<Record<CaseEntryType, string>> = {
  TRANSCRIPT: 'Intake description recorded',
  QUESTION: 'Follow-up asked',
  CLARIFICATION_QUESTION: 'Clarification requested',
  ANSWER: 'Patient answered',
  DESCRIPTION_EDIT: 'Patient corrected the description',
  ANSWER_EDIT: 'Patient corrected an answer',
  SUBMITTED: 'Visit submitted',
  FINAL_SUMMARY: 'Summary prepared',
};

function recordedEvents(visit: VisitDetail) {
  const events = [{ id: 'started', title: 'Visit started', at: visit.createdAt, text: '' }];
  const entries = [...visit.caseLog].sort((a, b) => a.sequenceNo - b.sequenceNo);
  for (const entry of entries) {
    const title = eventLabels[entry.type];
    if (!title) continue;
    const text = ['SUBMITTED', 'FINAL_SUMMARY'].includes(entry.type) ? ''
      : entry.type === 'ANSWER_EDIT' ? entry.content.replace(/^Q\d+:\s*/i, '') : entry.content;
    events.push({ id: `entry-${entry.sequenceNo}`, title, at: entry.createdAt, text });
  }
  if (!entries.some(({ type }) => type === 'SUBMITTED') && visit.submittedAt) {
    events.push({ id: 'submitted', title: 'Visit submitted', at: visit.submittedAt, text: '' });
  }
  if (visit.consultation?.savedAt) {
    events.push({ id: 'consultation', title: 'Consultation notes saved', at: visit.consultation.savedAt, text: '' });
  }
  return events.filter(({ at }) => at && Number.isFinite(new Date(at).getTime()))
    .sort((a, b) => Date.parse(a.at) - Date.parse(b.at));
}

export default function VisitTimeline({ visit, compact = false, mappedSites }: {
  visit: VisitDetail;
  compact?: boolean;
  mappedSites?: SymptomSite[];
}) {
  const { pathname, state } = useLocation();
  const events = recordedEvents(visit);
  const shown = compact ? events.slice(-3) : events;
  const timing = (mappedSites ?? symptomSites(visit, chiefConcern(visit))).flatMap((site) => {
    const duration = reportedDetails(site).find(({ label }) => label === 'Duration');
    return duration ? [{ id: site.id, title: [siteName(site), site.symptoms.join(', ')].filter(Boolean).join(' · '), duration: duration.text }] : [];
  });
  const shownTiming = compact ? timing.slice(0, 1) : timing;
  const headingId = compact ? 'timeline-preview-heading' : 'visit-timeline-heading';
  return (
    <section className={`visit-timeline${compact ? ' visit-timeline-preview' : ''}`} aria-labelledby={headingId}>
      <h2 id={headingId}><Icon name="history" /> Visit timeline</h2>
      {shownTiming.length > 0 && (
        <section className="timeline-reported" aria-label="Patient-reported symptom timing">
          <h3>Reported symptom timing</h3>
          <dl>{shownTiming.map(({ id, title, duration }) => <div key={id}><dt>{title}</dt><dd>{duration}</dd></div>)}</dl>
        </section>
      )}
      {shown.length > 0 ? (
        <ol className="visit-events">
          {shown.map(({ id, title, at, text }) => (
            <li key={id}>
              <time dateTime={at}>{formatDateTime(at)}</time>
              {!compact && text ? <details><summary>{title}</summary><p>{text}</p></details> : <strong>{title}</strong>}
            </li>
          ))}
        </ol>
      ) : <p className="muted small">No dated events recorded.</p>}
      {compact && <Link className="text-action" to={{ pathname, search: '?view=timeline' }} state={state}>
        View full timeline <Icon name="arrow" />
      </Link>}
    </section>
  );
}
