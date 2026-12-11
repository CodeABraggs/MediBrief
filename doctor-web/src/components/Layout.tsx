import { useEffect, useState } from 'react';
import { Link, NavLink, Outlet, useLocation } from 'react-router-dom';
import { useAuth } from '../auth';
import { initials } from '../format';
import Icon, { type IconName } from './Icon';

const links: { to: string; label: string; icon: IconName }[] = [
  { to: '/', label: 'Today’s queue', icon: 'grid' },
  { to: '/history', label: 'Visit history', icon: 'history' },
  { to: '/patients', label: 'Patients', icon: 'users' },
  { to: '/questions', label: 'Follow-up questions', icon: 'message' },
];

export default function Layout() {
  const { doctor, logout } = useAuth();
  const [hasUnsavedNotes, setHasUnsavedNotes] = useState(false);
  const { pathname, state } = useLocation();
  const source = typeof state?.from === 'string' ? state.from.split('?')[0] : '';
  const parent = pathname.startsWith('/visits/')
    ? (source.startsWith('/patients/') ? '/patients' : source === '/history' ? '/history' : '/')
    : null;

  useEffect(() => {
    window.scrollTo(0, 0);
  }, [pathname]);

  return (
    <div className="workspace">
      <a className="skip-main" href="#workspace-main">Skip to main content</a>
      <header className="sidebar">
        <Link to="/" className="brand">
          <span className="brand-mark"><Icon name="activity" /></span>
          <span>MediBrief<small>Doctor workspace</small></span>
        </Link>
        <nav className="side-nav" aria-label="Main navigation">
          {links.map(({ to, label, icon }, index) => (
            <NavLink key={to} to={to} end={to === '/'}
              className={`side-link ${index === 3 ? 'side-link-divider' : ''} ${parent === to ? 'active' : ''}`}>
              <Icon name={icon} /><span>{label}</span>
            </NavLink>
          ))}
        </nav>
        <div className="side-account">
          <span className="avatar">{initials(doctor?.fullName, 'DR')}</span>
          <span className="account-name"><strong>{doctor?.fullName}</strong><small>Doctor account</small></span>
          <button className="icon-btn" type="button" aria-label="Log out" title="Log out" onClick={() => {
            if (!hasUnsavedNotes || window.confirm('Log out and discard your unsaved consultation changes?')) logout();
          }}><Icon name="logout" /></button>
        </div>
      </header>
      <div className="workspace-content">
        <main className="page" id="workspace-main" tabIndex={-1}><Outlet context={setHasUnsavedNotes} /></main>
      </div>
    </div>
  );
}
