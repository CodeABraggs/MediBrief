import { Link, useLocation } from 'react-router-dom';
import { elapsedSince, formatDateTime, formatTime, initials, patientLine, titleCase } from '../format';
import type { QueueItem } from '../types';
import { patientName } from '../visitRecords';
import Icon from './Icon';
import StatusBadge from './StatusBadge';

export default function VisitTable({ items, today = false, nextVisitId, empty, onOpenVisit, onUpdateSeen, updatingVisit }: {
  items: QueueItem[];
  today?: boolean;
  nextVisitId?: number;
  empty: string;
  onOpenVisit?: (visitId: number) => void;
  onUpdateSeen?: (visit: QueueItem) => void;
  updatingVisit?: number | null;
}) {
  const { pathname, search } = useLocation();

  if (items.length === 0) return (
    <div className="empty illustrated-empty"><span className="icon-tile"><Icon name="file" /></span><p>{empty}</p></div>
  );

  return (
    <table className="table visit-table">
      <thead><tr><th>Patient</th><th>Chief complaint</th><th>{today ? 'Submitted' : 'Visit date'}</th><th>Intake status</th>
        {today && <th>Consultation</th>}</tr></thead>
      <tbody>
        {items.map((item) => (
          <tr key={item.visitId} data-next={item.visitId === nextVisitId || undefined}>
            <td className="record-patient">
              <Link className="record-link" id={today ? `queue-visit-${item.visitId}` : undefined}
                to={{ pathname: `/visits/${item.visitId}`, search: today ? '?view=overview' : '' }}
                state={{ from: pathname + search }} onClick={(event) => {
                  if (event.button === 0 && !event.metaKey && !event.ctrlKey && !event.shiftKey && !event.altKey) {
                    onOpenVisit?.(item.visitId);
                  }
                }}
                aria-label={`Open visit ${item.visitId} for ${patientName(item)}, ${formatDateTime(item.submittedAt)}`}>
                <span className="avatar" aria-hidden="true">{initials(item.patientName)}</span>
                <span><strong>{patientName(item)}</strong><small>{patientLine(item.patientAge, item.patientGender) || `Visit #${item.visitId}`}</small></span>
              </Link>
            </td>
            <td className="record-complaint">
              {item.chiefComplaint || 'Awaiting summary'}
              {item.hasWarnings && <span className="warn-dot" aria-label="Values to check" title="Values to check"><Icon name="alert" /></span>}
              {item.complaintCategory && <small>{titleCase(item.complaintCategory)}</small>}
            </td>
            <td className="record-date muted">
              {today ? <><time dateTime={item.submittedAt}>{formatTime(item.submittedAt)}</time>
                {item.seenAt ? <small>Seen at {formatTime(item.seenAt)}</small> : <small>{elapsedSince(item.submittedAt)}</small>}</>
                : formatDateTime(item.submittedAt)}
            </td>
            <td className="record-status"><StatusBadge status={item.status} />
              {!today && item.seenAt && <span className="badge badge-ok">Seen</span>}
              <Icon className="row-arrow" name="chevron" /></td>
            {today && <td className="record-consultation">
              <span className={item.seenAt ? 'badge badge-ok' : 'badge badge-wait'}>{item.seenAt ? 'Seen' : 'Waiting'}</span>
              {onUpdateSeen && <button className="btn queue-seen-action" type="button" disabled={updatingVisit != null}
                aria-label={`${item.seenAt ? 'Undo seen' : 'Mark as seen'} for ${patientName(item)}`}
                onClick={() => onUpdateSeen(item)}>
                {updatingVisit === item.visitId ? 'Updating…' : item.seenAt ? 'Undo seen' : 'Mark as seen'}
              </button>}
            </td>}
          </tr>
        ))}
      </tbody>
    </table>
  );
}
