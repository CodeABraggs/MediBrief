import { useEffect, useState } from 'react';
import { api } from '../api';

/**
 * Report files need the login token, so a plain <img src="/api/..."> would fail.
 * This hook downloads the file once and gives back a temporary object URL.
 */
export function useReportUrl(reportId: number | null) {
  const [url, setUrl] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    if (reportId == null) return;
    let objectUrl: string | null = null;
    let cancelled = false;
    setUrl(null);
    setFailed(false);
    api
      .reportFile(reportId)
      .then((blob) => {
        if (cancelled) return;
        objectUrl = URL.createObjectURL(blob);
        setUrl(objectUrl);
      })
      .catch(() => !cancelled && setFailed(true));
    return () => {
      cancelled = true;
      if (objectUrl) URL.revokeObjectURL(objectUrl);
    };
  }, [reportId]);

  return { url, failed };
}

export function ReportThumbnail({ id, contentType, name }: { id: number; contentType: string; name: string }) {
  const isPdf = contentType === 'application/pdf';
  const { url, failed } = useReportUrl(isPdf ? null : id);
  if (isPdf) return <div className="thumb thumb-pdf">PDF</div>;
  if (failed) return <div className="thumb thumb-empty">Not available</div>;
  if (!url) return <div className="thumb thumb-empty">Loading…</div>;
  return <img className="thumb" src={url} alt={name} />;
}

/** Full-size viewer shown in an overlay: images directly, PDFs in the browser's PDF viewer. */
export function ReportViewer({
  report,
  onClose,
}: {
  report: { id: number; contentType: string; originalFilename: string };
  onClose: () => void;
}) {
  const { url, failed } = useReportUrl(report.id);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onClose();
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose]);

  return (
    <div className="overlay" onClick={onClose} role="dialog" aria-modal="true">
      <div className="viewer" onClick={(e) => e.stopPropagation()}>
        <div className="viewer-bar">
          <strong>{report.originalFilename}</strong>
          <div className="row gap">
            {url && (
              <a className="btn btn-ghost" href={url} download={report.originalFilename}>
                Download
              </a>
            )}
            <button className="btn" onClick={onClose}>Close</button>
          </div>
        </div>
        <div className="viewer-body">
          {failed && <p className="muted">Could not load this file.</p>}
          {!failed && !url && <p className="muted">Loading…</p>}
          {url && report.contentType === 'application/pdf' && (
            <iframe title={report.originalFilename} src={url} className="viewer-pdf" />
          )}
          {url && report.contentType !== 'application/pdf' && (
            <img src={url} alt={report.originalFilename} className="viewer-img" />
          )}
        </div>
      </div>
    </div>
  );
}
