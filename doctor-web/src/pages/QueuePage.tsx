import { useState } from 'react';
import Icon, { type IconName } from '../components/Icon';
import VisitTable from '../components/VisitTable';
import { localDateKey, todayIso } from '../format';
import { newestFirst, useVisitRecords } from '../visitRecords';

export default function QueuePage() {
  const { records, error, loading, load } = useVisitRecords(30_000);
  const [filter, setFilter] = useState<'all' | 'ready' | 'progress' | 'failed'>('all');
  const today = todayIso();
  const visits = records?.filter((visit) => localDateKey(new Date(visit.submittedAt)) === today).sort(newestFirst) ?? [];
  const isInProgress = (status: string) => status !== 'READY' && status !== 'FAILED';
  const shown = visits.filter(({ status }) => filter === 'all' || (filter === 'ready' && status === 'READY') ||
    (filter === 'progress' && isInProgress(status)) || (filter === 'failed' && status === 'FAILED'));
  const metrics: { label: string; value: number; icon: IconName; tone: string }[] = [
    { label: 'Visits today', value: visits.length, icon: 'calendar', tone: '' },
    { label: 'Ready to review', value: visits.filter(({ status }) => status === 'READY').length, icon: 'check', tone: 'green' },
    { label: 'Preparing summaries', value: visits.filter(({ status }) => isInProgress(status)).length, icon: 'clock', tone: 'amber' },
    { label: 'Summary failed', value: visits.filter(({ status }) => status === 'FAILED').length, icon: 'alert', tone: 'rose' },
  ];

  return (
    <>
      <header className="page-head">
        <h1>Today’s queue</h1>
        <button className="btn" onClick={load} disabled={loading}><Icon name="refresh" /> Refresh</button>
      </header>

      <div className="metrics" aria-label="Visit statistics">
        {metrics.map(({ label, value, icon, tone }) => (
          <div className="card metric" key={label}>
            <span className={`icon-tile ${tone}`}><Icon name={icon} /></span>
            <strong>{records ? value : '—'}</strong><span>{label}</span>
          </div>
        ))}
      </div>

      <section className="card queue-panel" aria-label="Visit queue">
        <div className="queue-filters" role="group" aria-label="Queue status">
          {([['all', 'All visits'], ['ready', 'Ready'], ['progress', 'In progress'], ['failed', 'Failed']] as const).map(([id, label]) => (
            <button className={filter === id ? 'on' : ''} key={id} aria-pressed={filter === id} onClick={() => setFilter(id)}>{label}</button>
          ))}
        </div>
        {error && <div className="alert alert-error panel-alert" role="alert">{error}</div>}
        {records
          ? <VisitTable items={shown} today empty={filter === 'all' ? 'No visits have been submitted today.' : 'No visits match this status.'} />
          : loading && <p className="empty" role="status">Loading today’s queue…</p>}
      </section>
    </>
  );
}
