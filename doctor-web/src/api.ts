import type {
  AgentLog,
  AuthResponse,
  Consultation,
  PrescribedMedication,
  DoctorQuestion,
  QuestionCategory,
  QueueItem,
  VisitDetail,
  VisitStatus,
} from './types';

// Empty by default: in development Vite forwards /api to the backend.
const BASE_URL: string = import.meta.env.VITE_API_URL ?? '';

export class ApiError extends Error {
  status: number;
  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

let authToken: string | null = null;
let onUnauthorized: () => void = () => {};

export function setAuthToken(token: string | null) {
  authToken = token;
}

/** Called when the backend says the token is missing/expired (401). */
export function setUnauthorizedHandler(handler: () => void) {
  onUnauthorized = handler;
}

async function send(path: string, init: RequestInit = {}): Promise<Response> {
  const headers = new Headers(init.headers);
  if (authToken) headers.set('Authorization', `Bearer ${authToken}`);
  if (init.body && !headers.has('Content-Type')) headers.set('Content-Type', 'application/json');

  let response: Response;
  try {
    response = await fetch(BASE_URL + path, { ...init, headers });
  } catch {
    throw new ApiError(0, 'Cannot reach the server. Is the backend running?');
  }
  if (response.status === 401 && authToken) onUnauthorized();
  if (!response.ok) {
    let message = `Request failed (${response.status})`;
    try {
      const body = await response.json();
      if (body?.message) message = body.message;
    } catch {
      /* body was not JSON */
    }
    throw new ApiError(response.status, message);
  }
  return response;
}

async function json<T>(path: string, init?: RequestInit): Promise<T> {
  return (await send(path, init)).json() as Promise<T>;
}

export const api = {
  login: (username: string, password: string) =>
    json<AuthResponse>('/api/auth/login', { method: 'POST', body: JSON.stringify({ username, password }) }),

  queue: (filters: { status?: VisitStatus; date?: string }) => {
    const params = new URLSearchParams();
    if (filters.status) params.set('status', filters.status);
    if (filters.date) params.set('date', filters.date);
    const query = params.toString();
    return json<QueueItem[]>(`/api/doctor/visits${query ? `?${query}` : ''}`);
  },

  visit: (id: number) => json<VisitDetail>(`/api/doctor/visits/${id}`),
  retryVisit: (id: number) => json<VisitDetail>(`/api/doctor/visits/${id}/retry`, { method: 'POST' }),
  saveConsultation: (id: number, note: { insights: string; medicines: string; medications: PrescribedMedication[]; revision?: number }) =>
    json<Consultation | null>(`/api/doctor/visits/${id}/consultation`, {
      method: 'PUT', body: JSON.stringify(note),
    }),
  medicationSuggestions: (term: string, signal: AbortSignal) =>
    json<string[]>(`/api/doctor/medication-suggestions?${new URLSearchParams({ q: term })}`, { signal }),

  agentLogs: (id: number) => json<AgentLog[]>(`/api/doctor/visits/${id}/agent-logs`),

  /** Report files need the auth header, so they are fetched as blobs, not plain <img src>. */
  reportFile: async (id: number) => (await send(`/api/doctor/reports/${id}/file`)).blob(),

  questionCategories: () => json<QuestionCategory[]>('/api/doctor/question-categories'),

  /** The doctor's own follow-up questions. */
  questions: () => json<DoctorQuestion[]>('/api/doctor/questions'),

  addQuestion: (category: string, text: string) =>
    json<DoctorQuestion>('/api/doctor/questions', { method: 'POST', body: JSON.stringify({ category, text }) }),

  updateQuestion: (id: number, category: string, text: string) =>
    json<DoctorQuestion>(`/api/doctor/questions/${id}`, { method: 'PUT', body: JSON.stringify({ category, text }) }),

  deleteQuestion: async (id: number) => {
    await send(`/api/doctor/questions/${id}`, { method: 'DELETE' });
  },
};
