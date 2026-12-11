import { useCallback, useEffect, useRef, useState } from 'react';
import { api } from './api';
import { localDateKey, todayIso } from './format';
import type { QueueItem } from './types';

export function useVisitRecords(refreshMs?: number) {
  const [records, setRecords] = useState<QueueItem[]>();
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

  return { records, error, loading, load };
}

export function newestFirst(a: QueueItem, b: QueueItem) {
  return Date.parse(b.submittedAt) - Date.parse(a.submittedAt) || b.visitId - a.visitId;
}

export function nextWaitingVisit(records: QueueItem[], excludingId?: number) {
  const today = todayIso();
  return records.filter((visit) => !visit.seenAt && visit.visitId !== excludingId &&
    localDateKey(new Date(visit.submittedAt)) === today)
    .sort((a, b) => newestFirst(b, a))[0];
}

export function patientName(record: QueueItem) {
  return record.patientName || `Patient #${record.patientId}`;
}
