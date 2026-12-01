import type { ReactNode } from 'react';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { AuthProvider, useAuth } from './auth';
import Layout from './components/Layout';
import LoginPage from './pages/LoginPage';
import HistoryPage from './pages/HistoryPage';
import PatientsPage from './pages/PatientsPage';
import QuestionsPage from './pages/QuestionsPage';
import QueuePage from './pages/QueuePage';
import VisitPage from './pages/VisitPage';

function RequireLogin({ children }: { children: ReactNode }) {
  const { doctor } = useAuth();
  return doctor ? <>{children}</> : <Navigate to="/login" replace />;
}

export default function App() {
  return (
    <AuthProvider>
      <BrowserRouter>
        <Routes>
          <Route path="/login" element={<LoginPage />} />
          <Route element={<RequireLogin><Layout /></RequireLogin>}>
            <Route path="/" element={<QueuePage />} />
            <Route path="/history" element={<HistoryPage />} />
            <Route path="/patients" element={<PatientsPage />} />
            <Route path="/patients/:patientId" element={<PatientsPage />} />
            <Route path="/visits/:id" element={<VisitPage />} />
            <Route path="/questions" element={<QuestionsPage />} />
            <Route path="/question-banks/*" element={<Navigate to="/questions" replace />} />
          </Route>
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
      </BrowserRouter>
    </AuthProvider>
  );
}
