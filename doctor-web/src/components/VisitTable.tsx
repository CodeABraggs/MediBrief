import { Link, useLocation } from 'react-router-dom';
import { formatDateTime, formatTime, initials, patientLine, titleCase } from '../format';
import type { QueueItem } from '../types';
import { patientName } from '../visitRecords';
import Icon from './Icon';
import StatusBadge from './StatusBadge';

export default function VisitTable({ items, today = false, empty }: { items: QueueItem[]; today?: boolean; empty: string }) {
  const { pathname, search } = useLocation();

  if (items.length === 0) return (
    <div className="empty illustrated-empty"><span className="icon-tile"><Icon name="file" /></span><p>{empty}</p></div>
  );

  return (
    <table className="table visit-table">
      <thead><tr><th>Patient</th><th>Chief complaint</th><th>{today ? 'Time' : 'Visit date'}</th><th>Status</th></tr></thead>
      <tbody>
        {items.map((item) => (
          <tr key={item.visitId}>
            <td className="record-patient">
              <Link className="record-link" to={`/visits/${item.visitId}`} state={{ from: pathname + search }}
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
            <td className="record-date muted">{today ? formatTime(item.submittedAt) : formatDateTime(item.submittedAt)}</td>
            <td className="record-status"><StatusBadge status={item.status} /><Icon className="row-arrow" name="chevron" /></td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}
