import { useEffect, useRef, useState } from 'react';
import { api } from '../api';

/**
 * Report files need the login token, so a plain <img src="/api/..."> would fail.
 * This hook downloads the file once and gives back a temporary object URL.
 */
export function useReportUrl(reportId: number | null) {
  const [file, setFile] = useState<{ id: number; url: string | null } | null>(null);

  useEffect(() => {
    if (reportId == null) return;
    let objectUrl: string | null = null;
    let cancelled = false;
    setFile(null);
    api
      .reportFile(reportId)
      .then((blob) => {
        if (cancelled) return;
        objectUrl = URL.createObjectURL(blob);
        setFile({ id: reportId, url: objectUrl });
      })
      .catch(() => { if (!cancelled) setFile({ id: reportId, url: null }); });
    return () => {
      cancelled = true;
      if (objectUrl) URL.revokeObjectURL(objectUrl);
    };
  }, [reportId]);

  const current = file?.id === reportId ? file : null;
  return { url: current?.url ?? null, failed: current != null && current.url == null };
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
  inline = false,
  navigation,
}: {
  report: { id: number; contentType: string; originalFilename: string };
  onClose: () => void;
  inline?: boolean;
  navigation?: { position: number; total: number; previous?: () => void; next?: () => void };
}) {
  const { url, failed } = useReportUrl(report.id);
  const dialog = useRef<HTMLDialogElement>(null);
  const heading = useRef<HTMLElement>(null);
  const close = useRef(onClose);
  close.current = onClose;

  useEffect(() => {
    const viewer = dialog.current;
    const trigger = document.activeElement;
    viewer?.showModal();
    heading.current?.focus({ preventScroll: true });
    function onEscape(event: KeyboardEvent) {
      if (event.key === 'Escape' && heading.current?.closest('section')?.contains(document.activeElement)) close.current();
    }
    if (inline) window.addEventListener('keydown', onEscape);
    return () => {
      if (viewer?.open) viewer.close();
      if (inline) window.removeEventListener('keydown', onEscape);
      if (trigger instanceof HTMLElement && trigger.isConnected) trigger.focus({ preventScroll: true });
    };
  }, [inline]);

  const content = <>
        <div className="viewer-bar">
          <strong ref={inline ? heading : undefined} tabIndex={inline ? -1 : undefined}>{report.originalFilename}</strong>
          <div className="row gap">
            {url && (
              <a className="btn btn-ghost" href={url} download={report.originalFilename}>
                Download
              </a>
            )}
            <button className="btn" onClick={onClose} autoFocus={!inline}>Close</button>
          </div>
        </div>
        {navigation && <div className="viewer-navigation" aria-label="Browse attached reports">
          <button type="button" className="btn btn-ghost" disabled={!navigation.previous} onClick={navigation.previous}>
            Previous <span className="visually-hidden">report</span>
          </button>
          <span className="muted small" role="status">{navigation.position} of {navigation.total}</span>
          <button type="button" className="btn btn-ghost" disabled={!navigation.next} onClick={navigation.next}>
            Next <span className="visually-hidden">report</span>
          </button>
        </div>}
        <div key={report.id} className="viewer-body">
          {failed && <p className="muted" role="alert">Could not load this file.</p>}
          {!failed && !url && <p className="muted" role="status">Loading…</p>}
          {url && report.contentType === 'application/pdf' && (
            <iframe title={report.originalFilename} src={url} className="viewer-pdf" />
          )}
          {url && report.contentType !== 'application/pdf' && (
            <img src={url} alt={report.originalFilename} className="viewer-img" />
          )}
        </div>
  </>;
  if (inline) return <section className="card viewer viewer-inline" aria-label={'Original report: ' + report.originalFilename}>
    {content}
  </section>;
  return (
    <dialog ref={dialog} className="overlay" aria-label={report.originalFilename} onClick={onClose}
      onCancel={(event) => { event.preventDefault(); onClose(); }}>
      <div className="viewer" onClick={(event) => event.stopPropagation()}>
        {content}
      </div>
    </dialog>
  );
}
