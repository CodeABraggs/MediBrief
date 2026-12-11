import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { api } from '../api';
import { useAuth, type Doctor } from '../auth';
import Icon, { type IconName } from '../components/Icon';
import StatusBadge from '../components/StatusBadge';
import VisitTable from '../components/VisitTable';
import { elapsedSince, initials, localDateKey, todayIso } from '../format';
import { newestFirst, nextWaitingVisit, patientName, useVisitRecords } from '../visitRecords';
import type { QueueItem } from '../types';

type QueueFilter = 'all' | 'ready' | 'progress' | 'failed' | 'seen';
type QueueSort = 'oldest' | 'newest';
type QueueView = { filter: QueueFilter; search: string; sort: QueueSort; needsReview: boolean; returnTo?: { scroll: number; visitId: number } };
const queueViews = new WeakMap<Doctor, QueueView>();

export default function QueuePage() {
  const { doctor } = useAuth();
  const { records, error, loading, load } = useVisitRecords(30_000);
  const saved = doctor ? queueViews.get(doctor) : undefined;
  const [filter, setFilter] = useState<QueueFilter>(saved?.filter ?? 'all');
  const [search, setSearch] = useState(saved?.search ?? '');
  const [sort, setSort] = useState<QueueSort>(saved?.sort ?? 'oldest');
  const [needsReview, setNeedsReview] = useState(saved?.needsReview ?? false);
  const [updatingVisit, setUpdatingVisit] = useState<number | null>(null);
  const [statusError, setStatusError] = useState<string | null>(null);
  const returnView = useRef(saved?.returnTo);
  useEffect(() => {
    const view = returnView.current;
    if (!records || !view) return;
    const frame = requestAnimationFrame(() => {
      const target = document.getElementById(`queue-visit-${view.visitId}`) ?? document.getElementById('queue-heading');
      target?.focus({ preventScroll: true });
      window.scrollTo(0, view.scroll);
      returnView.current = undefined;
      if (doctor && saved) queueViews.set(doctor, {
        filter: saved.filter, search: saved.search, sort: saved.sort, needsReview: saved.needsReview,
      });
    });
    return () => cancelAnimationFrame(frame);
  }, [doctor, records, saved]);
  const today = todayIso();
  const visits = records?.filter((visit) => localDateKey(new Date(visit.submittedAt)) === today)
    .sort((a, b) => Number(!!a.seenAt) - Number(!!b.seenAt) ||
      (sort === 'newest' ? newestFirst(a, b) : newestFirst(b, a))) ?? [];
  const isInProgress = (status: string) => status !== 'READY' && status !== 'FAILED';
  const waiting = visits.filter(({ seenAt }) => !seenAt);
  const seenCount = visits.length - waiting.length;
  const next = nextWaitingVisit(waiting);
  const query = search.trim().toLowerCase();
  const shown = visits.filter(({ status, seenAt, patientName, visitId, chiefComplaint, hasWarnings }) => {
    const matchesStatus = filter === 'all' || (filter === 'seen' ? !!seenAt : !seenAt &&
      ((filter === 'ready' && status === 'READY') || (filter === 'progress' && isInProgress(status)) ||
        (filter === 'failed' && status === 'FAILED')));
    return matchesStatus && (!needsReview || hasWarnings) &&
      (!query || `${patientName ?? ''} ${chiefComplaint ?? ''} #${visitId}`.toLowerCase().includes(query));
  });
  const metrics: { id: QueueFilter; label: string; value: number; icon: IconName }[] = [
    { id: 'all', label: 'All visits', value: visits.length, icon: 'calendar' },
    { id: 'ready', label: 'Ready to review', value: waiting.filter(({ status }) => status === 'READY').length, icon: 'check' },
    { id: 'progress', label: 'In progress', value: waiting.filter(({ status }) => isInProgress(status)).length, icon: 'clock' },
    { id: 'failed', label: 'Summary failed', value: waiting.filter(({ status }) => status === 'FAILED').length, icon: 'alert' },
    { id: 'seen', label: 'Seen', value: seenCount, icon: 'users' },
  ];

  async function updateSeen(visit: QueueItem) {
    setUpdatingVisit(visit.visitId);
    setStatusError(null);
    try {
      await api.setConsultationSeen(visit.visitId, !visit.seenAt);
      await load();
    } catch (err) {
      setStatusError(err instanceof Error ? err.message : 'Could not update consultation status.');
    } finally {
      setUpdatingVisit(null);
    }
  }

  function rememberQueue(visitId: number) {
    if (doctor) queueViews.set(doctor, { filter, search, sort, needsReview, returnTo: { scroll: window.scrollY, visitId } });
  }

  return (
    <>
      <header className="overview-welcome">
        <div>
          <h1>Today’s queue</h1>
          <p><Icon name="calendar" /> <time dateTime={today}>
            {new Date().toLocaleDateString([], { weekday: 'long', month: 'long', day: 'numeric' })}
          </time></p>
        </div>
        <button className="btn" onClick={load} disabled={loading}><Icon name="refresh" /> Refresh queue</button>
      </header>

      <div className="overview-panels">
      {records && <section className="card next-patient" aria-labelledby="next-patient-heading">
        <div className="next-patient-heading">
          <h2 id="next-patient-heading">{next ? 'Next waiting patient' : 'No patients waiting'}</h2>
          {waiting.length > 0 && <span className="badge badge-neutral">{waiting.length} waiting</span>}
        </div>
        {next && <div className="next-patient-info">
          <span className="avatar" aria-hidden="true">{initials(next.patientName)}</span>
          <div>
            <p className="next-patient-name">{patientName(next)}</p>
              {next.chiefComplaint && <p className="next-patient-complaint">{next.chiefComplaint}</p>}
              <p className="next-patient-meta"><StatusBadge status={next.status} /> <span>{elapsedSince(next.submittedAt)}</span></p>
          </div>
        </div>}
        {next && <Link className="btn btn-primary" to={`/visits/${next.visitId}?view=overview`}
          state={{ from: '/' }} onClick={() => rememberQueue(next.visitId)}>Open visit <Icon name="arrow" /></Link>}
      </section>}

        <section className="card queue-panel" id="today-queue" aria-labelledby="queue-heading">
          <div className="panel-heading">
            <div>
              <h2 id="queue-heading" tabIndex={-1}>Visit list</h2>
              {records && <p role="status">{shown.length} of {visits.length} visits shown</p>}
            </div>
            {(filter !== 'all' || !!search || needsReview) && <button type="button" className="btn btn-ghost"
              onClick={() => { setFilter('all'); setSearch(''); setNeedsReview(false); }}>Clear filters</button>}
          </div>
          <div className="queue-tools">
            <div className="metrics" role="group" aria-label="Filter today’s queue by status">
              {metrics.map(({ id, label, value, icon }) => (
                <button type="button" className="metric" key={id} aria-pressed={filter === id}
                  aria-controls="queue-results" onClick={() => setFilter(id)}>
                  <Icon name={icon} /> <span>{label}</span> <strong>{records ? value : '—'}</strong>
                </button>
              ))}
            </div>
            <div className="queue-controls">
              <label className="search-field queue-search">
                <Icon name="search" />
                <input type="search" placeholder="Search today’s visits" aria-label="Search today’s visits"
                  value={search} onChange={(event) => setSearch(event.target.value)} />
              </label>
              <label className="queue-sort">
                <span>Sort by</span>
                <select value={sort} onChange={(event) => setSort(event.target.value === 'newest' ? 'newest' : 'oldest')}>
                  <option value="oldest">Longest waiting</option>
                  <option value="newest">Newest first</option>
                </select>
              </label>
              <label className="queue-review-toggle">
                <input type="checkbox" checked={needsReview} onChange={(event) => setNeedsReview(event.target.checked)} />
                Values to verify
              </label>
            </div>
          </div>
          {error && <div className="alert alert-error panel-alert" role="alert">{error}</div>}
          {statusError && <div className="alert alert-error panel-alert" role="alert">{statusError}</div>}
          <div id="queue-results">
            {records
              ? <VisitTable items={shown} today nextVisitId={next?.visitId}
                  empty={visits.length ? 'No visits match these filters.' : 'No visits have been submitted today.'}
                  onUpdateSeen={updateSeen} updatingVisit={updatingVisit}
                  onOpenVisit={rememberQueue} />
              : loading && <p className="empty" role="status">Loading today’s queue…</p>}
          </div>
        </section>
        <VisitActivity records={records} />
      </div>
    </>
  );
}

function VisitActivity({ records }: { records: QueueItem[] | undefined }) {
  const days = Array.from({ length: 7 }, (_, index) => {
    const date = new Date();
    date.setDate(date.getDate() + index - 6);
    return { key: localDateKey(date), day: date.toLocaleDateString([], { weekday: 'short' }),
      date: date.toLocaleDateString([], { weekday: 'long', month: 'short', day: 'numeric' }) };
  });
  const counts = new Map<string, number>();
  for (const { submittedAt } of records ?? []) {
    const date = localDateKey(new Date(submittedAt));
    counts.set(date, (counts.get(date) ?? 0) + 1);
  }
  const week = days.map((day) => ({ ...day, count: counts.get(day.key) ?? 0 }));
  const peak = Math.max(1, ...week.map(({ count }) => count));
  return (
    <section className="card visit-activity" aria-labelledby="activity-heading">
      <header className="panel-heading">
        <div><h2 id="activity-heading">Visit activity</h2><p>Last 7 days</p></div>
        <span className="icon-tile"><Icon name="activity" /></span>
      </header>
      {records ? <ul className="activity-chart" aria-label="Submitted visits by day">
        {week.map(({ key, day, date, count }) => <li key={key}><Link
          to={`/history?period=day&day=${key}`} className="activity-day-link"
          data-today={key === week.at(-1)?.key || undefined} aria-label={`${date}, ${count} submitted visits`}>
          <span className="activity-track" aria-hidden="true"><span style={{ height: `${count / peak * 100}%` }} /></span>
          <span className="activity-day" aria-hidden="true">{day}</span>
          <span className="activity-value" title={`${date}: ${count} submitted visits`} aria-hidden="true">{count}</span>
        </Link></li>)}
      </ul> : <p className="activity-empty muted">Visit counts are unavailable.</p>}
      <Link className="activity-link" to="/history">View visit history <Icon name="arrow" /></Link>
    </section>
  );
}
