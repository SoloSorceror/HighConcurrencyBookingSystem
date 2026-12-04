import { Film, LogIn, LogOut, Mail, MapPin, ShieldCheck, Ticket } from 'lucide-react';
import { useAuth } from '../context/AuthContext.jsx';

export function Navbar({
  cities,
  selectedCityId,
  onSelectCity,
  activeTab,
  onChangeTab,
  onOpenAuth,
  mailpitUrl
}) {
  const { user, isAuthenticated, isAdmin, logout } = useAuth();

  return (
    <header className="navbar">
      <div className="navbar-inner">
        <div className="brand" onClick={() => onChangeTab('explore')}>
          <div className="brand-mark">
            <Film size={20} />
          </div>
          <div>
            <span className="brand-title">CineLock</span>
            <span className="brand-sub">High-Concurrency Booking Engine</span>
          </div>
        </div>

        <nav className="nav-center" aria-label="Primary navigation">
          <button
            type="button"
            className={`nav-tab ${activeTab === 'explore' ? 'active' : ''}`}
            onClick={() => onChangeTab('explore')}
          >
            <Film size={15} />
            Explore Shows
          </button>
          <button
            type="button"
            className={`nav-tab ${activeTab === 'tickets' ? 'active' : ''}`}
            onClick={() => onChangeTab('tickets')}
          >
            <Ticket size={15} />
            My Tickets
          </button>
          {isAdmin && (
            <button
              type="button"
              className={`nav-tab ${activeTab === 'admin' ? 'active' : ''}`}
              onClick={() => onChangeTab('admin')}
            >
              <ShieldCheck size={15} />
              Admin Studio
            </button>
          )}
        </nav>

        <div className="nav-right">
          <label className="city-select-wrap">
            <MapPin size={14} color="#e11d48" />
            <select
              aria-label="Select City"
              value={selectedCityId}
              onChange={(e) => onSelectCity(e.target.value)}
            >
              {cities.length === 0 && <option value="">No cities</option>}
              {cities.map((c) => (
                <option key={c.id} value={String(c.id)}>
                  {c.name}
                </option>
              ))}
            </select>
          </label>

          <a
            href={mailpitUrl}
            target="_blank"
            rel="noreferrer"
            className="btn btn-ghost btn-sm"
            title="Inspect outgoing booking emails in Mailpit"
          >
            <Mail size={14} />
            Mailpit
          </a>

          {isAuthenticated ? (
            <div className="user-pill">
              <span>{user.name}</span>
              <span className={`role-chip ${isAdmin ? 'admin' : ''}`}>{user.role}</span>
              <button
                type="button"
                className="btn btn-ghost btn-sm"
                onClick={logout}
                style={{ padding: '4px 8px', border: 'none' }}
                title="Logout"
              >
                <LogOut size={14} />
              </button>
            </div>
          ) : (
            <button type="button" className="btn btn-primary btn-sm" onClick={onOpenAuth}>
              <LogIn size={14} />
              Sign In
            </button>
          )}
        </div>
      </div>
    </header>
  );
}
