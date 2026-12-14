import { useEffect } from 'react';
import { Link, NavLink, Outlet, useLocation } from 'react-router-dom';
import { useAuth } from '../auth';
import { initials } from '../format';
import Icon, { type IconName } from './Icon';

const links: { to: string; label: string; shortLabel: string; icon: IconName }[] = [
  { to: '/', label: 'Overview', shortLabel: 'Overview', icon: 'grid' },
  { to: '/history', label: 'Visit history', shortLabel: 'History', icon: 'history' },
  { to: '/patients', label: 'Patients', shortLabel: 'Patients', icon: 'users' },
  { to: '/questions', label: 'Follow-up questions', shortLabel: 'Questions', icon: 'message' },
];

export default function Layout() {
  const { doctor, logout } = useAuth();
  const { pathname, state } = useLocation();
  const source = typeof state?.from === 'string' ? state.from.split('?')[0] : '';
  const parent = pathname.startsWith('/visits/')
    ? (source.startsWith('/patients/') ? '/patients' : source === '/history' ? '/history' : '/')
    : null;
  const current = links.find(({ to }) => (parent ?? pathname) === to || (to !== '/' && pathname.startsWith(to + '/')));

  useEffect(() => {
    window.scrollTo(0, 0);
  }, [pathname]);

  return (
    <div className="workspace">
      <a href="#workspace-main" className="skip-link">Skip to content</a>
      <aside className="sidebar">
        <Link to="/" className="brand">
          <span className="brand-mark"><Icon name="activity" /></span>
          <span>MediBrief<small>Doctor workspace</small></span>
        </Link>
        <nav className="side-nav" aria-label="Main navigation">
          {links.map(({ to, label, shortLabel, icon }) => (
            <NavLink key={to} to={to} end={to === '/'} aria-label={label}
              aria-current={parent === to ? 'location' : undefined}
              className={`side-link ${parent === to ? 'active' : ''}`}>
              <Icon name={icon} /><span className="side-label">{label}</span><span className="side-label-short">{shortLabel}</span>
            </NavLink>
          ))}
        </nav>
        <div className="side-account">
          <span className="avatar">{initials(doctor?.fullName, 'DR')}</span>
          <span className="account-name"><strong>{doctor?.fullName}</strong><small>Doctor account</small></span>
          <button className="icon-btn" type="button" aria-label="Log out" title="Log out" onClick={logout}><Icon name="logout" /></button>
        </div>
      </aside>
      <div className="workspace-content">
        <header className="workspace-bar">
          <span>Workspace</span><Icon name="chevron" /><strong>{parent ? 'Visit record' : current?.label}</strong>
          <span className="spacer" />
          <span className="workspace-date"><Icon name="calendar" />{new Date().toLocaleDateString([], { weekday: 'short', month: 'short', day: 'numeric' })}</span>
        </header>
        <main id="workspace-main" tabIndex={-1} className="page"><Outlet /></main>
      </div>
    </div>
  );
}
