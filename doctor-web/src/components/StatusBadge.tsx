import type { VisitStatus } from '../types';

const LABELS: Record<VisitStatus, string> = {
  CREATED: 'Created',
  TRANSCRIBING: 'Transcribing',
  SUMMARISING: 'Summarising',
  FOLLOW_UP: 'Patient answering',
  REVIEW: 'Patient checking',
  FORMATTING: 'Formatting',
  READY: 'Ready',
  FAILED: 'Failed',
};

export default function StatusBadge({ status }: { status: VisitStatus }) {
  const tone = status === 'READY' ? 'ok' : status === 'FAILED' ? 'bad' : 'neutral';
  return <span className={`badge badge-${tone}`}>{LABELS[status]}</span>;
}
