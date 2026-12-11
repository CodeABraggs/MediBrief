// Local calendar dates keep the dashboard and its filters in the same time zone.
export function localDateKey(d: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

export function todayIso(): string {
  return localDateKey(new Date());
}

export function formatTime(iso: string): string {
  return new Date(iso).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
}

export function elapsedSince(iso: string): string | null {
  const minutes = Math.floor((Date.now() - Date.parse(iso)) / 60_000);
  if (!Number.isFinite(minutes)) return null;
  if (minutes < 1) return 'Just now';
  if (minutes < 60) return `${minutes} min ago`;
  const hours = Math.floor(minutes / 60);
  const remaining = minutes % 60;
  return remaining ? `${hours} hr ${remaining} min ago` : `${hours} hr ago`;
}

export function formatDate(iso: string): string {
  return new Date(iso).toLocaleDateString([], { day: 'numeric', month: 'short', year: 'numeric' });
}

export function formatDateTime(iso: string): string {
  return `${formatDate(iso)} · ${formatTime(iso)}`;
}

export function titleCase(text: string | null | undefined): string {
  return text?.toLowerCase().split(/[_\s-]+/).map((word) => word.charAt(0).toUpperCase() + word.slice(1)).join(' ') ?? '';
}

export function patientLine(age: number | null, gender: string | null): string {
  return [age != null ? `${age} y` : null, gender ? titleCase(gender) : null].filter(Boolean).join(' · ');
}

export function initials(name: string | null | undefined, fallback = 'PT'): string {
  return name?.replace(/^dr\.?\s+/i, '').trim().split(/\s+/).filter(Boolean).slice(0, 2)
    .map((word) => word[0]).join('').toUpperCase() || fallback;
}
