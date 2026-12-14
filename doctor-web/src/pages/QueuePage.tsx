import { Link, useLocation, useSearchParams } from 'react-router-dom';
import Icon, { type IconName } from '../components/Icon';
import VisitTable from '../components/VisitTable';
import { formatTime, localDateKey } from '../format';
import { matchesVisit, newestFirst, patientName, useVisitRecords } from '../visitRecords';

const queueStatuses = [
  { id: 'all', label: 'Submitted', icon: 'calendar' },
  { id: 'ready', label: 'Ready to review', icon: 'check' },
  { id: 'progress', label: 'Summary in progress', icon: 'clock' },
  { id: 'failed', label: 'Summary failed', icon: 'alert' },
] as const satisfies readonly { id: string; label: string; icon: IconName }[];

type QueueStatus = typeof queueStatuses[number]['id'];

function queueStatus(status: string): Exclude<QueueStatus, 'all'> {
  if (status === 'READY') return 'ready';
  if (status === 'FAILED') return 'failed';
  return 'progress';
}

export default function QueuePage() {
  const { records, loadedAt, error, loading, load } = useVisitRecords(30_000);
  const { state } = useLocation();
  const [params, setParams] = useSearchParams();
  const selectedStatus = queueStatuses.find(status => status.id === params.get('status')) ?? queueStatuses[0];
  const search = typeof state?.queueSearch === 'string' ? state.queueSearch : '';
  const flagged = params.get('flagged') === '1';
  const sort = params.get('sort') ?? 'newest';
  const now = new Date();
  const today = localDateKey(now);
  const visits = records?.filter(visit => localDateKey(new Date(visit.submittedAt)) === today) ?? [];
  const counts = { all: visits.length, ready: 0, progress: 0, failed: 0 };
  for (const visit of visits) counts[queueStatus(visit.status)]++;
  const shown = visits.filter(visit => (
    (selectedStatus.id === 'all' || queueStatus(visit.status) === selectedStatus.id)
    && (!flagged || visit.hasWarnings) && matchesVisit(visit, search)
  )).sort((a, b) => {
    if (sort === 'oldest') return newestFirst(b, a);
    if (sort === 'patient') return patientName(a).localeCompare(patientName(b)) || newestFirst(a, b);
    return newestFirst(a, b);
  });
  const hasFilters = search !== '' || selectedStatus.id !== 'all' || flagged || sort !== 'newest';

  function change(key: string, value: string) {
    const next = new URLSearchParams(params);
    if (value) next.set(key, value);
    else next.delete(key);
    setParams(next, { replace: true, state: { queueSearch: search } });
  }

  return (
    <>
      <header className="page-head queue-hero">
        <div>
          <h1>Today’s queue</h1>
          <time className="queue-date" dateTime={today}>
            <Icon name="calendar" />{new Intl.DateTimeFormat(undefined, { dateStyle: 'full' }).format(now)}
          </time>
        </div>
        <div className="queue-hero-actions">
          <Link to="/history" className="btn queue-history-link"><Icon name="history" /> Visit history</Link>
          <button className="btn" type="button" onClick={() => void load()} disabled={loading}>
            <Icon name="refresh" /> Refresh
          </button>
        </div>
      </header>

      <div className="metrics" role="group" aria-label="Filter today's visits by status">
        {queueStatuses.map(({ id, label, icon }) => (
          <button type="button" className="metric" data-status={id} key={id}
            aria-pressed={selectedStatus.id === id} aria-controls="today-visits"
            onClick={() => change('status', id === 'all' ? '' : id)}>
            <span className="metric-top"><span className="metric-icon"><Icon name={icon} /></span><Icon name="arrow" className="metric-arrow" /></span>
            <strong>{records ? counts[id] : '—'}</strong><span>{label}</span>
          </button>
        ))}
      </div>

      <section id="today-visits" className="card queue-panel" aria-labelledby="today-visits-heading">
        <div className="panel-heading queue-panel-heading">
          <h2 id="today-visits-heading">{selectedStatus.id === 'all' ? 'Submitted visits' : selectedStatus.label}</h2>
          {loadedAt && <span className="queue-refresh-time">
            {loading ? 'Refreshing…' : error ? 'Last loaded ' : 'Updated '}
            {!loading && <time dateTime={loadedAt}>{formatTime(loadedAt)}</time>}
          </span>}
        </div>
        <div className="queue-tools">
          <label className="search-control">
            <span>Search visits</span>
            <span className="search-field"><Icon name="search" />
              <input type="search" value={search} placeholder="Patient, complaint or visit ID"
                onChange={event => setParams(params, { replace: true, state: { queueSearch: event.target.value } })} />
            </span>
          </label>
          <label className="queue-sort">
            <span>Sort by</span>
            <select value={sort} onChange={event => change('sort', event.target.value === 'newest' ? '' : event.target.value)}>
              <option value="newest">Newest first</option>
              <option value="oldest">Oldest first</option>
              <option value="patient">Patient name</option>
            </select>
          </label>
          <label className="queue-verification">
            <input type="checkbox" checked={flagged} onChange={event => change('flagged', event.target.checked ? '1' : '')} />
            <Icon name="alert" /> Needs verification
          </label>
        </div>
        <div className="queue-list-meta">
          <span className="queue-count" role="status">
            {records && (shown.length === visits.length
              ? `${shown.length} ${shown.length === 1 ? 'visit' : 'visits'}`
              : `${shown.length} of ${visits.length} visits`)}
          </span>
          {hasFilters && <button type="button" className="btn btn-ghost"
            onClick={() => setParams({}, { replace: true, state: null })}>Clear filters</button>}
        </div>
        {error && <div className="alert alert-error panel-alert" role="alert">{error}</div>}
        {records
          ? <VisitTable items={shown} today empty={visits.length ? 'No visits match these filters.' : 'No visits have been submitted today.'} />
          : loading && <p className="empty" role="status">Loading today’s queue…</p>}
      </section>
    </>
  );
}
