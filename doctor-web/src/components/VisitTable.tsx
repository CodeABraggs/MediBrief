import { Link, useLocation } from 'react-router-dom';
import { formatDateTime, formatTime, initials, patientLine, titleCase } from '../format';
import type { QueueItem } from '../types';
import { patientName } from '../visitRecords';
import Icon from './Icon';
import StatusBadge from './StatusBadge';

export default function VisitTable({ items, today = false, empty }: { items: QueueItem[]; today?: boolean; empty: string }) {
  const { pathname, search, state } = useLocation();

  if (items.length === 0) return (
    <div className="empty illustrated-empty"><span className="icon-tile"><Icon name="file" /></span><p>{empty}</p></div>
  );

  return (
    <table className="table visit-table">
      <thead><tr><th scope="col">Patient</th><th scope="col">Chief complaint</th>
        <th scope="col">{today ? 'Submitted' : 'Visit date'}</th><th scope="col">Summary status</th></tr></thead>
      <tbody>
        {items.map((item) => (
          <tr key={item.visitId}>
            <td className="record-patient">
              <Link className="record-link" to={`/visits/${item.visitId}`}
                state={{ from: pathname + search, returnState: state }}
                aria-label={`Open visit ${item.visitId} for ${patientName(item)}, ${formatDateTime(item.submittedAt)}${item.hasWarnings ? ', details to verify' : ''}`}>
                <span className="avatar" aria-hidden="true">{initials(item.patientName)}</span>
                <span><strong>{patientName(item)}</strong><small>{patientLine(item.patientAge, item.patientGender) || (item.patientName && `Patient #${item.patientId}`)}</small></span>
              </Link>
            </td>
            <td className="record-complaint">
              {item.chiefComplaint || (item.status === 'READY' ? 'Not recorded' : item.status === 'FAILED' ? 'Summary unavailable' : 'Awaiting summary')}
              {item.complaintCategory && <small>{titleCase(item.complaintCategory)}</small>}
            </td>
            <td className="record-date muted"><time dateTime={item.submittedAt}>
              {today ? formatTime(item.submittedAt) : formatDateTime(item.submittedAt)}
            </time><small>Visit #{item.visitId}</small></td>
            <td className="record-status">
              <span className="record-state"><StatusBadge status={item.status} /><Icon className="row-arrow" name="chevron" /></span>
              {item.hasWarnings && <span className="record-warning"><Icon name="alert" /> Verify details</span>}
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}
