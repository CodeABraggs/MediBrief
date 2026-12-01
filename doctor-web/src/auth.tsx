import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { api, setAuthToken, setUnauthorizedHandler } from './api';

export interface Doctor {
  token: string;
  userId: number;
  fullName: string;
}

interface AuthState {
  doctor: Doctor | null;
  login: (email: string, password: string) => Promise<void>;
  logout: () => void;
}

const STORAGE_KEY = 'medibrief.doctor';
const AuthContext = createContext<AuthState | null>(null);

// Browser storage can be unavailable (private mode, blocked site data), so every
// access is wrapped: the app still works, the doctor just logs in again.
function loadSaved(): Doctor | null {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    return raw ? (JSON.parse(raw) as Doctor) : null;
  } catch {
    return null;
  }
}

function save(doctor: Doctor | null) {
  try {
    if (doctor) localStorage.setItem(STORAGE_KEY, JSON.stringify(doctor));
    else localStorage.removeItem(STORAGE_KEY);
  } catch {
    /* ignore */
  }
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const [doctor, setDoctor] = useState<Doctor | null>(() => {
    const saved = loadSaved();
    setAuthToken(saved?.token ?? null);
    return saved;
  });

  const logout = useCallback(() => {
    setAuthToken(null);
    save(null);
    setDoctor(null);
  }, []);

  useEffect(() => setUnauthorizedHandler(logout), [logout]);

  const login = useCallback(async (email: string, password: string) => {
    const res = await api.login(email, password);
    if (res.role !== 'DOCTOR') {
      throw new Error('This website is for doctors. Patients should use the mobile app.');
    }
    const d: Doctor = { token: res.token, userId: res.userId, fullName: res.fullName };
    setAuthToken(d.token);
    save(d);
    setDoctor(d);
  }, []);

  const value = useMemo(() => ({ doctor, login, logout }), [doctor, login, logout]);
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthState {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used inside AuthProvider');
  return ctx;
}
