import { useState, type FormEvent } from 'react';
import { Navigate } from 'react-router-dom';
import { useAuth } from '../auth';
import Icon from '../components/Icon';

export default function LoginPage() {
  const { doctor, login } = useAuth();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string>();
  const [busy, setBusy] = useState(false);

  if (doctor) return <Navigate to="/" replace />;

  async function submit(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setError(undefined);
    try {
      await login(email.trim(), password);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Login failed');
    } finally {
      setBusy(false);
    }
  }

  return (
    <main className="login-wrap">
      <aside className="login-intro">
        <div className="brand"><span className="brand-mark"><Icon name="activity" /></span>MediBrief</div>
        <div>
          <p>Doctor workspace</p>
          <h2>Know the case before the consultation.</h2>
          <p>Review pre-visit summaries, check the original reports, and see each patient’s visit history.</p>
        </div>
        <Icon name="activity" className="login-art" />
      </aside>
      <div className="login-main">
        <form className="login" onSubmit={submit}>
          <div>
            <h1>Sign in</h1>
            <p className="muted">Use your MediBrief doctor account.</p>
          </div>
          <label>Email address<input type="email" autoComplete="username" value={email} onChange={(e) => setEmail(e.target.value)} required /></label>
          <label>Password<input type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} required /></label>
          {error && <div className="alert alert-error" role="alert">{error}</div>}
          <button className="btn btn-primary" disabled={busy} type="submit">{busy ? 'Signing in…' : 'Sign in'}<Icon name="arrow" /></button>
        </form>
      </div>
    </main>
  );
}
