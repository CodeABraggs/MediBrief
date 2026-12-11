import type { ReactNode } from 'react';
import { createBrowserRouter, Navigate, RouterProvider } from 'react-router-dom';
import { AuthProvider, useAuth } from './auth';
import Layout from './components/Layout';
import LoginPage from './pages/LoginPage';
import HistoryPage from './pages/HistoryPage';
import QuestionsPage from './pages/QuestionsPage';
import QueuePage from './pages/QueuePage';

function RequireLogin({ children }: { children: ReactNode }) {
  const { doctor } = useAuth();
  return doctor ? <>{children}</> : <Navigate to="/login" replace />;
}

async function loadPatientsPage() {
  return { Component: (await import('./pages/PatientsPage')).default };
}

const router = createBrowserRouter([
  { path: '/login', element: <LoginPage /> },
  {
    element: <RequireLogin><Layout /></RequireLogin>,
    hydrateFallbackElement: <main className="page" role="status">Loading workspace…</main>,
    children: [
      { path: '/', element: <QueuePage /> },
      { path: '/history', element: <HistoryPage /> },
      { path: '/patients', lazy: loadPatientsPage },
      { path: '/patients/:patientId', lazy: loadPatientsPage },
      { path: '/visits/:id', lazy: async () => ({ Component: (await import('./pages/VisitPage')).default }) },
      { path: '/questions', element: <QuestionsPage /> },
      { path: '/question-banks/*', element: <Navigate to="/questions" replace /> },
    ],
  },
  { path: '*', element: <Navigate to="/" replace /> },
]);

export default function App() {
  return <AuthProvider><RouterProvider router={router} /></AuthProvider>;
}
