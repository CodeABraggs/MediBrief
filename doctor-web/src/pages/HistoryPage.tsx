import { useLocation, useSearchParams } from 'react-router-dom';
import Icon from '../components/Icon';
import VisitTable from '../components/VisitTable';
import { localDateKey, todayIso } from '../format';
import { matchesVisit, newestFirst, patientName, useVisitRecords } from '../visitRecords';

const PAGE_SIZE = 20;
const periods = [
  ['all', 'All dates'], ['day', 'Specific date'], ['month', 'Month'], ['year', 'Year'], ['range', 'Date range'],
] as const;

export default function HistoryPage() {
  const { records, error, loading, load } = useVisitRecords();
  const { state } = useLocation();
  const [params, setParams] = useSearchParams();
  const search = typeof state?.historySearch === 'string' ? state.historySearch : params.get('q') ?? '';
  const period = params.get('period') ?? 'all';
  const today = todayIso();
  const day = params.get('day') ?? today;
  const month = params.get('month') ?? today.slice(0, 7);
  const year = params.get('year') ?? today.slice(0, 4);
  const from = params.get('start') ?? '';
  const to = params.get('end') ?? '';
  const sort = params.get('sort') ?? 'newest';
  const flagged = params.get('flagged') === '1';
  const invalidRange = period === 'range' && !!from && !!to && from > to;
  const years = [...new Set([today.slice(0, 4), year, ...(records ?? []).map((item) => localDateKey(new Date(item.submittedAt)).slice(0, 4))])].sort().reverse();

  function change(key: string, value: string) {
    const next = new URLSearchParams(params);
    if (value) next.set(key, value);
    else next.delete(key);
    if (key !== 'page') next.delete('page');
    next.delete('q');
    setParams(next, { replace: true, state: { historySearch: search } });
  }

  function changeSearch(searchText: string) {
    const next = new URLSearchParams(params);
    next.delete('q');
    next.delete('page');
    setParams(next, { replace: true, state: { historySearch: searchText } });
  }

  const shown = (records ?? []).filter((item) => {
    if (flagged && !item.hasWarnings) return false;
    const date = localDateKey(new Date(item.submittedAt));
    if (period === 'day' && day && day !== date) return false;
    if (period === 'month' && month && !date.startsWith(month)) return false;
    if (period === 'year' && !date.startsWith(year)) return false;
    if (period === 'range' && ((from && date < from) || (to && date > to))) return false;
    return matchesVisit(item, search);
  }).sort((a, b) => {
    if (sort === 'oldest') return newestFirst(b, a);
    if (sort === 'patient') return patientName(a).localeCompare(patientName(b)) || newestFirst(a, b);
    return newestFirst(a, b);
  });
  const pages = Math.max(1, Math.ceil(shown.length / PAGE_SIZE));
  const page = Math.min(pages, Math.max(1, Math.trunc(Number(params.get('page'))) || 1));
  const offset = (page - 1) * PAGE_SIZE;

  return (
    <>
      <header className="page-head"><h1>Visit history</h1></header>
      <section className="card" aria-label="Visit history records">
        <div className="filter-bar">
          <label className="search-control"><span>Search visits</span><span className="search-field"><Icon name="search" />
            <input type="search" value={search} placeholder="Patient, complaint or visit ID" onChange={e => changeSearch(e.target.value)} /></span></label>
          <label>Date filter<select value={period} onChange={(e) => change('period', e.target.value)}>{periods.map(([id, label]) => <option value={id} key={id}>{label}</option>)}</select></label>
          {period === 'day' && <label>Visit date<input type="date" value={day} onChange={(e) => change('day', e.target.value)} /></label>}
          {period === 'month' && <label>Visit month<input type="month" value={month} onChange={(e) => change('month', e.target.value)} /></label>}
          {period === 'year' && <label>Visit year<select value={year} onChange={(e) => change('year', e.target.value)}>{years.map((value) => <option key={value}>{value}</option>)}</select></label>}
          {period === 'range' && <>
            <label>From<input type="date" value={from} onChange={(e) => change('start', e.target.value)} /></label>
            <label>Through<input type="date" value={to} onChange={(e) => change('end', e.target.value)} /></label>
          </>}
          <label>Sort by<select value={sort} onChange={(e) => change('sort', e.target.value)}><option value="newest">Newest first</option><option value="oldest">Oldest first</option><option value="patient">Patient name</option></select></label>
          <label className="queue-verification">
            <input type="checkbox" checked={flagged} onChange={event => change('flagged', event.target.checked ? '1' : '')} />
            <Icon name="alert" /> Needs verification
          </label>
        </div>
        <div className="record-count">
          <span role="status">{records && !invalidRange ? `${shown.length} ${shown.length === 1 ? 'visit' : 'visits'}` : ''}</span>
          {(params.size > 0 || search !== '') && <button className="btn btn-ghost" onClick={() => setParams({}, { replace: true, state: null })}>Clear filters</button>}
        </div>
        {error && <div className="alert alert-error panel-alert" role="alert">{error} <button className="btn" onClick={load}>Try again</button></div>}
        {invalidRange && <div className="alert alert-error panel-alert" role="alert">Choose an end date on or after the start date.</div>}
        {!records && loading && <p className="empty" role="status">Loading visit history…</p>}
        {records && !invalidRange && <VisitTable items={shown.slice(offset, offset + PAGE_SIZE)} empty="No visits match these filters." />}
        {pages > 1 && !invalidRange && <div className="pagination">
          <span>Page {page} of {pages}</span>
          <button className="btn" disabled={page === 1} onClick={() => change('page', String(page - 1))}>Previous</button>
          <button className="btn" disabled={page === pages} onClick={() => change('page', String(page + 1))}>Next</button>
        </div>}
      </section>
    </>
  );
}
