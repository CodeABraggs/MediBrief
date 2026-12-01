import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useAuth } from '../auth';
import Icon, { type IconName } from '../components/Icon';
import VisitTable from '../components/VisitTable';
import { localDateKey, todayIso } from '../format';
import { newestFirst, useVisitRecords } from '../visitRecords';

const quickLinks: { to: string; title: string; detail: string; icon: IconName; tone: string }[] = [
  { to: '/history', title: 'Visit history', detail: 'Find a visit by date', icon: 'history', tone: 'violet' },
  { to: '/patients', title: 'Patient directory', detail: 'Open a patient’s timeline', icon: 'users', tone: 'green' },
];

export default function QueuePage() {
  const { doctor } = useAuth();
  const { records, error, loading, load } = useVisitRecords(30_000);
  const [filter, setFilter] = useState<'all' | 'ready' | 'progress' | 'failed'>('all');
  const today = todayIso();
  const visits = records?.filter((visit) => localDateKey(new Date(visit.createdAt)) === today).sort(newestFirst) ?? [];
  const isInProgress = (status: string) => status !== 'READY' && status !== 'FAILED';
  const shown = visits.filter(({ status }) => filter === 'all' || (filter === 'ready' && status === 'READY') ||
    (filter === 'progress' && isInProgress(status)) || (filter === 'failed' && status === 'FAILED'));
  const metrics: { label: string; value: number; icon: IconName; tone: string }[] = [
    { label: 'Today’s visits', value: visits.length, icon: 'calendar', tone: 'violet' },
    { label: 'Ready to review', value: visits.filter(({ status }) => status === 'READY').length, icon: 'check', tone: 'green' },
    { label: 'Intake in progress', value: visits.filter(({ status }) => isInProgress(status)).length, icon: 'clock', tone: 'amber' },
    { label: 'Patients to date', value: new Set(records?.map(({ patientId }) => patientId)).size, icon: 'users', tone: 'blue' },
  ];

  return (
    <>
      <section className="welcome">
        <div>
          <div className="welcome-date"><Icon name="calendar" />{new Date().toLocaleDateString([], { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' })}</div>
          <h1>Welcome, {doctor?.fullName}</h1>
          <p>Review today’s pre-visit intakes and follow your patients over time.</p>
        </div>
        <Link className="btn welcome-link" to="/history">Browse visit history <Icon name="arrow" /></Link>
        <Icon name="activity" className="welcome-art" />
      </section>

      <div className="metrics" aria-label="Visit statistics">
        {metrics.map(({ label, value, icon, tone }) => (
          <div className="card metric" key={label}>
            <span className={`icon-tile ${tone}`}><Icon name={icon} /></span>
            <strong>{records ? value : '—'}</strong><span>{label}</span>
          </div>
        ))}
      </div>

      <div className="dashboard-grid">
        <section className="card queue-panel">
          <div className="panel-heading">
            <div><h2>Today’s queue</h2><p>Visits started today</p></div>
            <button className="btn" onClick={load} disabled={loading}><Icon name="refresh" /> Refresh</button>
          </div>
          <div className="queue-filters" role="group" aria-label="Queue status">
            {([['all', 'All visits'], ['ready', 'Ready'], ['progress', 'In progress'], ['failed', 'Failed']] as const).map(([id, label]) => (
              <button className={filter === id ? 'on' : ''} key={id} aria-pressed={filter === id} onClick={() => setFilter(id)}>{label}</button>
            ))}
          </div>
          {error && <div className="alert alert-error panel-alert" role="alert">{error}</div>}
          {records
            ? <VisitTable items={shown} today empty={filter === 'all' ? 'No visits have started today.' : 'No visits match this status.'} />
            : loading && <p className="empty" role="status">Loading today’s queue…</p>}
        </section>

        <aside className="card shortcuts">
          <div className="panel-heading"><h2>Quick access</h2></div>
          {quickLinks.map(({ to, title, detail, icon, tone }) => (
            <Link key={to} to={to} className="shortcut">
              <span className={`icon-tile ${tone}`}><Icon name={icon} /></span>
              <span><strong>{title}</strong><small>{detail}</small></span>
              <Icon name="chevron" />
            </Link>
          ))}
        </aside>
      </div>
    </>
  );
}
