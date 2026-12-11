import { useEffect } from 'react';
import { Link, NavLink, Outlet, useLocation } from 'react-router-dom';
import { useAuth } from '../auth';
import { initials } from '../format';
import Icon, { type IconName } from './Icon';

const links: { to: string; label: string; icon: IconName }[] = [
  { to: '/', label: 'Overview', icon: 'grid' },
  { to: '/history', label: 'Visit history', icon: 'history' },
  { to: '/patients', label: 'Patients', icon: 'users' },
  { to: '/questions', label: 'Follow-up questions', icon: 'message' },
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
      <aside className="sidebar">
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
          <button className="icon-btn" type="button" aria-label="Log out" title="Log out" onClick={logout}><Icon name="logout" /></button>
        </div>
      </aside>
      <div className="workspace-content">
        <header className="workspace-bar">
          <span>Workspace</span><Icon name="chevron" /><strong>{parent ? 'Visit record' : current?.label}</strong>
          <span className="spacer" />
          <span className="workspace-date"><Icon name="calendar" />{new Date().toLocaleDateString([], { weekday: 'short', month: 'short', day: 'numeric' })}</span>
        </header>
        <main className="page"><Outlet /></main>
      </div>
    </div>
  );
}
