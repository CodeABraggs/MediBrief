import { useCallback, useEffect, useRef, useState } from 'react';
import { api } from './api';
import type { QueueItem } from './types';

export function useVisitRecords(refreshMs?: number) {
  const [records, setRecords] = useState<QueueItem[]>();
  const [loadedAt, setLoadedAt] = useState<string>();
  const [error, setError] = useState<string>();
  const [loading, setLoading] = useState(true);
  const request = useRef(0);

  const load = useCallback(async () => {
    const current = ++request.current;
    setLoading(true);
    try {
      const data = await api.queue({});
      if (request.current !== current) return;
      setRecords(data);
      setLoadedAt(new Date().toISOString());
      setError(undefined);
    } catch (err) {
      if (request.current === current) setError(err instanceof Error ? err.message : 'Could not load visits.');
    } finally {
      if (request.current === current) setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
    const timer = refreshMs ? setInterval(load, refreshMs) : undefined;
    return () => {
      request.current++;
      clearInterval(timer);
    };
  }, [load, refreshMs]);

  return { records, loadedAt, error, loading, load };
}

export function newestFirst(a: QueueItem, b: QueueItem) {
  return Date.parse(b.submittedAt) - Date.parse(a.submittedAt) || b.visitId - a.visitId;
}

export function patientName(record: QueueItem) {
  return record.patientName || `Patient #${record.patientId}`;
}

export function matchesVisit(record: QueueItem, search: string): boolean {
  const words = search.trim().toLocaleLowerCase().split(/\s+/).filter(Boolean);
  const searchable = [patientName(record), record.chiefComplaint, record.complaintCategory?.replace(/[_-]/g, ' '),
    `visit #${record.visitId}`, `patient #${record.patientId}`].join(' ').toLocaleLowerCase();
  return words.every(word => searchable.includes(word));
}
