import { Link, useLocation, useParams, useSearchParams } from 'react-router-dom';
import Icon from '../components/Icon';
import StatusBadge from '../components/StatusBadge';
import VisitComparison from '../components/VisitComparison';
import { formatDate, formatDateTime, initials, patientLine, titleCase } from '../format';
import type { QueueItem } from '../types';
import { newestFirst, patientName, useVisitRecords } from '../visitRecords';

export default function PatientsPage() {
  const { patientId } = useParams();
  const { pathname, search: query } = useLocation();
  const { records, error, loading, load } = useVisitRecords();
  const [params, setParams] = useSearchParams();
  const search = params.get('q') ?? '';
  const sort = params.get('sort') ?? 'recent';
  const patients = new Map<number, QueueItem[]>();
  for (const record of [...(records ?? [])].sort(newestFirst)) {
    const visits = patients.get(record.patientId);
    if (visits) visits.push(record);
    else patients.set(record.patientId, [record]);
  }

  const patientVisits = patientId ? patients.get(Number(patientId)) : undefined;
  const lastVisit = patientVisits?.[0];
  const comparing = !!patientVisits && patientVisits.length >= 2 && params.get('compare') === '1';
  const laterId = patientVisits?.find(({ visitId }) => visitId === Number(params.get('later')))?.visitId ?? lastVisit?.visitId;
  const selectedIndex = patientVisits?.findIndex(({ visitId }) => visitId === laterId) ?? -1;
  const previousVisit = selectedIndex >= 0 ? patientVisits?.[selectedIndex + 1] : undefined;
  const earlierId = patientVisits?.find(({ visitId }) => visitId !== laterId && visitId === Number(params.get('earlier')))?.visitId ??
    previousVisit?.visitId ??
    patientVisits?.find(({ visitId }) => visitId !== laterId)?.visitId;
  const directory = [...patients.values()].filter(([item]) =>
    [patientName(item).toLowerCase(), String(item.patientId)].some((value) => value.includes(search.trim().toLowerCase())),
  ).sort(([a], [b]) => sort === 'name' ? patientName(a).localeCompare(patientName(b)) : newestFirst(a, b));

  function filter(key: string, value: string) {
    const next = new URLSearchParams(params);
    if (value) next.set(key, value);
    else next.delete(key);
    setParams(next, { replace: true });
  }

  function toggleComparison() {
    const next = new URLSearchParams(params);
    if (comparing) {
      next.delete('compare');
      next.delete('earlier');
      next.delete('later');
    } else next.set('compare', '1');
    setParams(next, { replace: true });
  }

  return (
    <>
      {patientId && <Link to="/patients" className="back-link"><Icon name="back" /> Patient directory</Link>}
      <div className="page-head">
        <div className="row gap">
          {lastVisit && <span className="avatar avatar-large">{initials(lastVisit.patientName)}</span>}
          <div>
            <h1>{lastVisit ? patientName(lastVisit) : patientId ? 'Patient timeline' : 'Patients'}</h1>
            <p className="page-intro muted">{lastVisit ? [patientLine(lastVisit.patientAge, lastVisit.patientGender), `Patient #${lastVisit.patientId}`].filter(Boolean).join(' · ') : patientId ? 'Visits with this patient' : 'Browse your patients and open their visit timelines.'}</p>
          </div>
        </div>
      </div>
      {error && <div className="alert alert-error" role="alert">{error} <button className="btn" onClick={load}>Try again</button></div>}
      {!records && loading && <p className="empty" role="status">Loading patient records…</p>}
      {patientId && records && !lastVisit && <div className="card empty">No visits found for this patient.</div>}
      {patientVisits && <section className="card">
        <div className="panel-heading">
          <div><h2>Visit timeline</h2><p>{patientVisits.length} {patientVisits.length === 1 ? 'visit' : 'visits'}</p></div>
          {patientVisits.length >= 2 && <button type="button" className="btn" aria-expanded={comparing} onClick={toggleComparison}>
            {comparing ? 'Close comparison' : 'Compare visits'}
          </button>}
        </div>
        {params.get('compare') === '1' && patientVisits.length < 2 &&
          <p className="panel-alert muted" role="status">A second visit is needed to compare records.</p>}
        {comparing && earlierId != null && laterId != null && <VisitComparison key={patientId}
          visits={patientVisits} earlierId={earlierId} laterId={laterId} onChange={(field, id) => filter(field, String(id))} />}
        <ol className="timeline">
          {patientVisits.map((item) => (
            <li key={item.visitId}>
              <span className="timeline-dot"><Icon name="file" /></span>
              <Link to={`/visits/${item.visitId}`} state={{ from: pathname + query }} className="timeline-link">
                <span><small>{formatDateTime(item.submittedAt)} · Visit #{item.visitId}</small>
                  <strong>{item.chiefComplaint || titleCase(item.complaintCategory) || 'Pre-visit intake'}</strong></span>
                <StatusBadge status={item.status} />{item.seenAt && <span className="badge badge-ok">Seen</span>}
                <Icon name="chevron" className="row-arrow" />
              </Link>
            </li>
          ))}
        </ol>
      </section>}
      {!patientId && records && <section className="card">
        <div className="filter-bar">
          <label className="search-control"><span>Find a patient</span><span className="search-field"><Icon name="search" /><input value={search} onChange={(e) => filter('q', e.target.value)} placeholder="Name or patient ID" /></span></label>
          <label>Sort by<select value={sort} onChange={(e) => filter('sort', e.target.value)}><option value="recent">Most recent visit</option><option value="name">Patient name</option></select></label>
        </div>
        <div className="record-count" role="status">{directory.length} {directory.length === 1 ? 'patient' : 'patients'}</div>
        {directory.length === 0 && <div className="empty illustrated-empty"><span className="icon-tile"><Icon name="users" /></span><p>{search ? 'No patients match your search.' : 'Your patients will appear here after their first intake.'}</p></div>}
        <ul className="directory">
          {directory.map(([item, ...earlier]) => (
            <li key={item.patientId}><Link to={`/patients/${item.patientId}`} className="directory-link">
              <span className="avatar">{initials(item.patientName)}</span>
              <span className="directory-name"><strong>{patientName(item)}</strong><small>{patientLine(item.patientAge, item.patientGender) || `Patient #${item.patientId}`}</small></span>
              <span className="directory-visit"><strong>{earlier.length + 1} {earlier.length ? 'visits' : 'visit'}</strong><small>Last intake {formatDate(item.submittedAt)}</small></span>
              <Icon name="chevron" className="row-arrow" />
            </Link></li>
          ))}
        </ul>
      </section>}
    </>
  );
}
