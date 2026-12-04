import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  AlertTriangle,
  ArrowRight,
  Building2,
  CalendarClock,
  CheckCircle2,
  Film,
  Grid3X3,
  MapPin,
  Plus,
  ShieldCheck,
  Trash2
} from 'lucide-react';
import {
  createCity,
  createMovie,
  createScreen,
  createShow,
  createTheatre,
  getAdminMovies,
  getAdminScreenShows,
  getAdminScreens,
  getTheatres
} from '../api/client.js';
import { useAuth } from '../context/AuthContext.jsx';

function defaultStartTimeUtcInput() {
  const future = new Date(Date.now() + 26 * 3600 * 1000);
  future.setMinutes(0, 0, 0);
  return future.toISOString().slice(0, 16);
}

function toUtcIso(dtLocalStr) {
  if (!dtLocalStr) return '';
  return dtLocalStr.endsWith('Z') ? dtLocalStr : `${dtLocalStr}:00Z`;
}

function formatUtcWindow(startIso, endIso) {
  const s = new Date(startIso);
  const e = new Date(endIso);
  const datePart = s.toISOString().slice(0, 10);
  const startTime = s.toISOString().slice(11, 16);
  const endTime = e.toISOString().slice(11, 16);
  return `${datePart} · ${startTime}–${endTime} UTC`;
}

export function AdminStudioView({
  cities,
  selectedCityId,
  onCitiesChanged,
  onJumpToExplore,
  onNotify
}) {
  const { isAdmin } = useAuth();
  const [subTab, setSubTab] = useState('cities');

  // Shared cascaded selections
  const [studioCityId, setStudioCityId] = useState(() => selectedCityId || '');
  const [theatres, setTheatres] = useState([]);
  const [studioTheatreId, setStudioTheatreId] = useState('');
  const [screens, setScreens] = useState([]);
  const [studioScreenId, setStudioScreenId] = useState('');
  const [movies, setMovies] = useState([]);
  const [screenShows, setScreenShows] = useState([]);

  const [submitting, setSubmitting] = useState(false);
  const [lastScheduledShow, setLastScheduledShow] = useState(null);

  // Forms
  const [cityForm, setCityForm] = useState({ name: '', state: '' });
  const [theatreForm, setTheatreForm] = useState({ name: '', address: '' });
  const [screenForm, setScreenForm] = useState({
    name: 'Screen 1',
    rows: [
      { rowLabel: 'A', seatCount: 8, seatType: 'REGULAR' },
      { rowLabel: 'B', seatCount: 8, seatType: 'PREMIUM' },
      { rowLabel: 'C', seatCount: 6, seatType: 'RECLINER' }
    ]
  });
  const [movieForm, setMovieForm] = useState({
    title: '',
    language: 'English',
    genre: 'Sci-Fi',
    durationMins: 150,
    releaseDate: new Date().toISOString().slice(0, 10)
  });
  const [showForm, setShowForm] = useState({
    movieId: '',
    startTimeUtc: defaultStartTimeUtcInput(),
    regularPrice: '250.00',
    premiumPrice: '400.00',
    reclinerPrice: '650.00'
  });

  // Keep studioCityId initialized from cities
  useEffect(() => {
    if (!studioCityId && (selectedCityId || cities.length > 0)) {
      setStudioCityId(selectedCityId || String(cities[0].id));
    }
  }, [cities, selectedCityId, studioCityId]);

  const loadGlobalMovies = useCallback(async () => {
    if (!isAdmin) return;
    try {
      const list = await getAdminMovies();
      setMovies(list || []);
      if (list?.length > 0) {
        setShowForm((prev) => ({
          ...prev,
          movieId: prev.movieId && list.some((m) => String(m.id) === String(prev.movieId))
            ? prev.movieId
            : String(list[0].id)
        }));
      }
    } catch (err) {
      onNotify('error', err.message, err.errorCode);
    }
  }, [isAdmin, onNotify]);

  const loadCityTheatres = useCallback(async (cityId) => {
    if (!cityId) {
      setTheatres([]);
      setStudioTheatreId('');
      return;
    }
    try {
      const list = await getTheatres(cityId);
      setTheatres(list || []);
      if (list?.length > 0) {
        setStudioTheatreId((prev) =>
          list.some((t) => String(t.id) === String(prev)) ? prev : String(list[0].id)
        );
      } else {
        setStudioTheatreId('');
        setScreens([]);
        setStudioScreenId('');
      }
    } catch (err) {
      onNotify('error', err.message, err.errorCode);
    }
  }, [onNotify]);

  const loadTheatreScreens = useCallback(async (theatreId) => {
    if (!isAdmin || !theatreId) {
      setScreens([]);
      setStudioScreenId('');
      return;
    }
    try {
      const list = await getAdminScreens(theatreId);
      setScreens(list || []);
      if (list?.length > 0) {
        setStudioScreenId((prev) =>
          list.some((s) => String(s.id) === String(prev)) ? prev : String(list[0].id)
        );
      } else {
        setStudioScreenId('');
        setScreenShows([]);
      }
    } catch (err) {
      onNotify('error', err.message, err.errorCode);
    }
  }, [isAdmin, onNotify]);

  const loadScreenSchedule = useCallback(async (screenId) => {
    if (!isAdmin || !screenId) {
      setScreenShows([]);
      return;
    }
    try {
      const list = await getAdminScreenShows(screenId);
      setScreenShows(list || []);
    } catch (err) {
      onNotify('error', err.message, err.errorCode);
    }
  }, [isAdmin, onNotify]);

  useEffect(() => {
    loadGlobalMovies();
  }, [loadGlobalMovies]);

  useEffect(() => {
    loadCityTheatres(studioCityId);
  }, [studioCityId, loadCityTheatres]);

  useEffect(() => {
    loadTheatreScreens(studioTheatreId);
  }, [studioTheatreId, loadTheatreScreens]);

  useEffect(() => {
    loadScreenSchedule(studioScreenId);
  }, [studioScreenId, loadScreenSchedule]);

  const activeCity = cities.find((c) => String(c.id) === String(studioCityId));
  const activeTheatre = theatres.find((t) => String(t.id) === String(studioTheatreId));
  const activeMovie = movies.find((m) => String(m.id) === String(showForm.movieId));

  const previewTotalSeats = useMemo(
    () => screenForm.rows.reduce((sum, r) => sum + (Number(r.seatCount) || 0), 0),
    [screenForm.rows]
  );

  // Compute planned show window & client-side overlap preview
  const plannedWindow = useMemo(() => {
    if (!showForm.startTimeUtc || !activeMovie) return null;
    const startMs = Date.parse(toUtcIso(showForm.startTimeUtc));
    if (Number.isNaN(startMs)) return null;
    const endMs = startMs + activeMovie.durationMins * 60 * 1000;
    const overlapping = screenShows.filter((existing) => {
      const exStart = Date.parse(existing.startTime);
      const exEnd = Date.parse(existing.endTime);
      return startMs < exEnd && endMs > exStart;
    });
    return {
      startIso: new Date(startMs).toISOString(),
      endIso: new Date(endMs).toISOString(),
      overlapping
    };
  }, [showForm.startTimeUtc, activeMovie, screenShows]);

  if (!isAdmin) {
    return (
      <div className="empty-state">
        <ShieldCheck size={32} color="#f59e0b" style={{ marginBottom: 8 }} />
        <h2 style={{ margin: '0 0 8px', fontFamily: 'var(--font-display)' }}>Admin Access Required</h2>
        <p style={{ margin: 0 }}>
          Sign in with <span className="mono">admin@ticketbooking.com / Admin@123</span> to access Admin Studio.
        </p>
      </div>
    );
  }

  async function handleCreateCity(e) {
    e.preventDefault();
    setSubmitting(true);
    try {
      const created = await createCity(cityForm);
      onNotify('success', `Added ${created.name}, ${created.state} (#${created.id}) and evicted Redis cities cache.`);
      setCityForm({ name: '', state: '' });
      setStudioCityId(String(created.id));
      await onCitiesChanged(String(created.id));
    } catch (err) {
      onNotify('error', err.message, err.errorCode);
    } finally {
      setSubmitting(false);
    }
  }

  async function handleCreateTheatre(e) {
    e.preventDefault();
    if (!studioCityId) return;
    setSubmitting(true);
    try {
      const created = await createTheatre({
        cityId: Number(studioCityId),
        name: theatreForm.name,
        address: theatreForm.address
      });
      onNotify('success', `Added theatre "${created.name}" in ${activeCity?.name || `City #${studioCityId}`}.`);
      setTheatreForm({ name: '', address: '' });
      await loadCityTheatres(studioCityId);
      setStudioTheatreId(String(created.id));
    } catch (err) {
      onNotify('error', err.message, err.errorCode);
    } finally {
      setSubmitting(false);
    }
  }

  async function handleCreateScreen(e) {
    e.preventDefault();
    if (!studioTheatreId) return;
    setSubmitting(true);
    try {
      const created = await createScreen({
        theatreId: Number(studioTheatreId),
        name: screenForm.name,
        rows: screenForm.rows.map((r) => ({
          rowLabel: r.rowLabel,
          seatCount: Number(r.seatCount),
          seatType: r.seatType
        }))
      });
      onNotify('success', `Created screen "${created.name}" (#${created.id}) with ${created.totalSeats} physical seats.`);
      await loadTheatreScreens(studioTheatreId);
      setStudioScreenId(String(created.id));
    } catch (err) {
      onNotify('error', err.message, err.errorCode);
    } finally {
      setSubmitting(false);
    }
  }

  async function handleCreateMovie(e) {
    e.preventDefault();
    setSubmitting(true);
    try {
      const created = await createMovie({
        ...movieForm,
        durationMins: Number(movieForm.durationMins)
      });
      onNotify('success', `Added movie "${created.title}" (${created.durationMins} mins) to global catalog.`);
      setMovieForm((m) => ({ ...m, title: '' }));
      await loadGlobalMovies();
      setShowForm((s) => ({ ...s, movieId: String(created.id) }));
    } catch (err) {
      onNotify('error', err.message, err.errorCode);
    } finally {
      setSubmitting(false);
    }
  }

  async function handleCreateShow(e) {
    e.preventDefault();
    if (!studioScreenId || !showForm.movieId) return;
    setSubmitting(true);
    setLastScheduledShow(null);
    try {
      const created = await createShow({
        movieId: Number(showForm.movieId),
        screenId: Number(studioScreenId),
        startTime: toUtcIso(showForm.startTimeUtc),
        regularPrice: Number(showForm.regularPrice),
        premiumPrice: Number(showForm.premiumPrice),
        reclinerPrice: Number(showForm.reclinerPrice)
      });
      const utcDate = created.startTime.slice(0, 10);
      setLastScheduledShow({ show: created, cityId: studioCityId, utcDate });
      onNotify(
        'success',
        `Scheduled Show #${created.id} (${created.movieTitle} @ ${created.theatreName} · ${created.screenName}).`
      );
      await loadScreenSchedule(studioScreenId);
    } catch (err) {
      onNotify('error', err.message, err.errorCode);
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 18 }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-end', gap: 12, flexWrap: 'wrap' }}>
        <div>
          <h1 style={{ margin: 0, fontFamily: 'var(--font-display)', fontSize: 24 }}>Admin Catalog Studio</h1>
          <p style={{ margin: '4px 0 0', fontSize: 13, color: 'var(--text-secondary)' }}>
            Provision cities (like Guwahati or Hyderabad), theatres, custom seat layouts, movies, and non-overlapping shows.
          </p>
        </div>

        <div className="pill active mono" style={{ cursor: 'default' }}>
          Context: {activeCity?.name || 'None'} → {activeTheatre?.name || 'No Theatre'} ({screens.length} screens)
        </div>
      </div>

      {/* 4 Workflow Tabs */}
      <div className="filter-row">
        {[
          ['cities', '1. Cities & Theatres', MapPin],
          ['screens', '2. Screens & Seat Layout', Grid3X3],
          ['movies', '3. Movies Library', Film],
          ['shows', '4. Schedule Show (Overlap-Aware)', CalendarClock]
        ].map(([id, label, Icon]) => (
          <button
            key={id}
            type="button"
            className={`pill ${subTab === id ? 'active' : ''}`}
            onClick={() => setSubTab(id)}
            style={{ display: 'inline-flex', alignItems: 'center', gap: 6 }}
          >
            <Icon size={13} />
            {label}
          </button>
        ))}
      </div>

      {/* TAB 1: CITIES & THEATRES */}
      {subTab === 'cities' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 8 }}>
              <h2 style={{ margin: 0, fontFamily: 'var(--font-display)', fontSize: 17 }}>
                Cities ({cities.length})
              </h2>
              <span className="muted" style={{ fontSize: 12 }}>Click a city card to manage its theatres & screens</span>
            </div>

            <div className="admin-cards-grid">
              {cities.map((c) => {
                const isSelected = String(c.id) === String(studioCityId);
                return (
                  <div
                    key={c.id}
                    className={`admin-item-card ${isSelected ? 'active' : ''}`}
                    style={{ cursor: 'pointer' }}
                    onClick={() => setStudioCityId(String(c.id))}
                  >
                    <div>
                      <div style={{ fontWeight: 600, fontSize: 15 }}>{c.name}</div>
                      <div style={{ fontSize: 12, color: 'var(--text-secondary)' }}>{c.state} · City #{c.id}</div>
                    </div>
                    <span className="mono" style={{ fontSize: 11, color: isSelected ? '#fda4af' : 'var(--text-muted)' }}>
                      {isSelected ? 'Selected' : 'Select City'}
                    </span>
                  </div>
                );
              })}
            </div>

            <hr className="divider" />

            <form onSubmit={handleCreateCity} className="form-grid">
              <div>
                <label className="field-label">New City Name</label>
                <input
                  className="input"
                  placeholder="e.g. Guwahati or Hyderabad"
                  value={cityForm.name}
                  onChange={(e) => setCityForm({ ...cityForm, name: e.target.value })}
                  required
                />
              </div>
              <div>
                <label className="field-label">State</label>
                <input
                  className="input"
                  placeholder="e.g. Assam or Telangana"
                  value={cityForm.state}
                  onChange={(e) => setCityForm({ ...cityForm, state: e.target.value })}
                  required
                />
              </div>
              <div style={{ display: 'flex', alignItems: 'flex-end' }}>
                <button type="submit" className="btn btn-primary" disabled={submitting}>
                  <Plus size={14} /> Add City
                </button>
              </div>
            </form>
          </div>

          <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 8 }}>
              <h2 style={{ margin: 0, fontFamily: 'var(--font-display)', fontSize: 17 }}>
                Theatres in {activeCity?.name || 'Selected City'} ({theatres.length})
              </h2>
              {theatres.length > 0 && (
                <button type="button" className="btn btn-sm" onClick={() => setSubTab('screens')}>
                  Configure Screens <ArrowRight size={13} />
                </button>
              )}
            </div>

            {theatres.length === 0 ? (
              <div style={{ fontSize: 13, color: 'var(--text-secondary)' }}>
                No theatres in {activeCity?.name || 'this city'} yet. Add one below!
              </div>
            ) : (
              <div className="admin-cards-grid">
                {theatres.map((t) => {
                  const isSel = String(t.id) === String(studioTheatreId);
                  return (
                    <div key={t.id} className={`admin-item-card ${isSel ? 'active' : ''}`}>
                      <div>
                        <div style={{ display: 'flex', alignItems: 'center', gap: 6, fontWeight: 600 }}>
                          <Building2 size={14} color="#e11d48" />
                          <span>{t.name}</span>
                        </div>
                        <div style={{ fontSize: 12, color: 'var(--text-secondary)', marginTop: 4 }}>
                          {t.address}
                        </div>
                      </div>
                      <button
                        type="button"
                        className="btn btn-sm"
                        onClick={() => {
                          setStudioTheatreId(String(t.id));
                          setSubTab('screens');
                        }}
                      >
                        Manage Screens <ArrowRight size={12} />
                      </button>
                    </div>
                  );
                })}
              </div>
            )}

            <hr className="divider" />

            <form onSubmit={handleCreateTheatre} className="form-grid">
              <div>
                <label className="field-label">New Theatre in {activeCity?.name || 'City'}</label>
                <input
                  className="input"
                  placeholder="e.g. PVR City Center or AMB Cinemas"
                  value={theatreForm.name}
                  onChange={(e) => setTheatreForm({ ...theatreForm, name: e.target.value })}
                  required
                />
              </div>
              <div>
                <label className="field-label">Address</label>
                <input
                  className="input"
                  placeholder="e.g. GS Road, Christian Basti"
                  value={theatreForm.address}
                  onChange={(e) => setTheatreForm({ ...theatreForm, address: e.target.value })}
                  required
                />
              </div>
              <div style={{ display: 'flex', alignItems: 'flex-end' }}>
                <button type="submit" className="btn btn-primary" disabled={submitting || !studioCityId}>
                  <Plus size={14} /> Add Theatre
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* TAB 2: SCREENS & VISUAL SEAT BUILDER */}
      {subTab === 'screens' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          <div className="card form-grid">
            <div>
              <label className="field-label">City</label>
              <select className="select" value={studioCityId} onChange={(e) => setStudioCityId(e.target.value)}>
                {cities.map((c) => (
                  <option key={c.id} value={String(c.id)}>{c.name} ({c.state})</option>
                ))}
              </select>
            </div>
            <div>
              <label className="field-label">Theatre</label>
              <select className="select" value={studioTheatreId} onChange={(e) => setStudioTheatreId(e.target.value)}>
                {theatres.length === 0 && <option value="">No theatres in city</option>}
                {theatres.map((t) => (
                  <option key={t.id} value={String(t.id)}>{t.name} (#{t.id})</option>
                ))}
              </select>
            </div>
          </div>

          <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
            <h2 style={{ margin: 0, fontFamily: 'var(--font-display)', fontSize: 17 }}>
              Existing Screens at {activeTheatre?.name || 'Selected Theatre'} ({screens.length})
            </h2>
            {screens.length === 0 ? (
              <div style={{ fontSize: 13, color: 'var(--text-secondary)' }}>
                No screens configured yet. Use the layout builder below to create your first screen and seats.
              </div>
            ) : (
              <div className="admin-cards-grid">
                {screens.map((sc) => {
                  const isSel = String(sc.id) === String(studioScreenId);
                  return (
                    <div key={sc.id} className={`admin-item-card ${isSel ? 'active' : ''}`}>
                      <div>
                        <div style={{ fontWeight: 600, fontSize: 15 }}>{sc.name}</div>
                        <div className="mono" style={{ fontSize: 12, color: 'var(--text-secondary)', marginTop: 3 }}>
                          Screen #{sc.id} · {sc.totalSeats} seats
                        </div>
                      </div>
                      <button
                        type="button"
                        className="btn btn-sm"
                        onClick={() => {
                          setStudioScreenId(String(sc.id));
                          setSubTab('shows');
                        }}
                      >
                        Schedule Show <ArrowRight size={12} />
                      </button>
                    </div>
                  );
                })}
              </div>
            )}
          </div>

          <form className="card" onSubmit={handleCreateScreen} style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 8 }}>
              <h2 style={{ margin: 0, fontFamily: 'var(--font-display)', fontSize: 17 }}>
                Create Screen & Seat Layout ({previewTotalSeats} total seats)
              </h2>
              <button
                type="button"
                className="btn btn-sm"
                onClick={() =>
                  setScreenForm((s) => ({
                    ...s,
                    rows: [
                      ...s.rows,
                      {
                        rowLabel: String.fromCharCode(65 + (s.rows.length % 26)),
                        seatCount: 8,
                        seatType: 'REGULAR'
                      }
                    ]
                  }))
                }
              >
                <Plus size={13} /> Add Row
              </button>
            </div>

            <div style={{ maxWidth: 320 }}>
              <label className="field-label">Screen Name</label>
              <input
                className="input"
                placeholder="e.g. IMAX Laser or Audi 1"
                value={screenForm.name}
                onChange={(e) => setScreenForm({ ...screenForm, name: e.target.value })}
                required
              />
            </div>

            {screenForm.rows.map((row, idx) => (
              <div key={idx} style={{ display: 'grid', gridTemplateColumns: '1fr 1fr 1.3fr auto', gap: 8 }}>
                <input
                  className="input mono"
                  value={row.rowLabel}
                  placeholder="Row (A)"
                  maxLength={10}
                  onChange={(e) => {
                    const next = [...screenForm.rows];
                    next[idx] = { ...row, rowLabel: e.target.value.toUpperCase() };
                    setScreenForm({ ...screenForm, rows: next });
                  }}
                  required
                />
                <input
                  className="input"
                  type="number"
                  min={1}
                  max={50}
                  value={row.seatCount}
                  onChange={(e) => {
                    const next = [...screenForm.rows];
                    next[idx] = { ...row, seatCount: e.target.value };
                    setScreenForm({ ...screenForm, rows: next });
                  }}
                  required
                />
                <select
                  className="select"
                  value={row.seatType}
                  onChange={(e) => {
                    const next = [...screenForm.rows];
                    next[idx] = { ...row, seatType: e.target.value };
                    setScreenForm({ ...screenForm, rows: next });
                  }}
                >
                  <option value="REGULAR">REGULAR (Green)</option>
                  <option value="PREMIUM">PREMIUM (Sky Blue)</option>
                  <option value="RECLINER">RECLINER (Amber)</option>
                </select>
                <button
                  type="button"
                  className="btn btn-danger-outline btn-sm"
                  disabled={screenForm.rows.length <= 1}
                  onClick={() =>
                    setScreenForm({ ...screenForm, rows: screenForm.rows.filter((_, i) => i !== idx) })
                  }
                >
                  <Trash2 size={13} />
                </button>
              </div>
            ))}

            {/* Live Auditorium Preview */}
            <div className="collapsible-box" style={{ padding: 14 }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', fontSize: 12, color: 'var(--text-secondary)' }}>
                <span>Live Auditorium Seat Preview</span>
                <span className="mono">Screen Front ↑</span>
              </div>
              <div style={{ display: 'flex', flexDirection: 'column', gap: 7, overflowX: 'auto' }}>
                {screenForm.rows.map((row, idx) => {
                  const count = Math.min(50, Math.max(0, Number(row.seatCount) || 0));
                  return (
                    <div key={`${row.rowLabel}-${idx}`} style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                      <span className="seat-row-tag">{row.rowLabel || '?'}</span>
                      <div style={{ display: 'flex', gap: 4, flexWrap: 'nowrap' }}>
                        {Array.from({ length: count }, (_, seatIdx) => (
                          <span key={seatIdx} className={`seat-preview-tile ${row.seatType}`}>
                            {row.rowLabel}{seatIdx + 1}
                          </span>
                        ))}
                      </div>
                    </div>
                  );
                })}
              </div>
            </div>

            <div>
              <button type="submit" className="btn btn-primary" disabled={submitting || !studioTheatreId}>
                Create Screen & Generate {previewTotalSeats} Seats
              </button>
            </div>
          </form>
        </div>
      )}

      {/* TAB 3: MOVIES LIBRARY */}
      {subTab === 'movies' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          <form className="card" onSubmit={handleCreateMovie} style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
            <div>
              <h2 style={{ margin: 0, fontFamily: 'var(--font-display)', fontSize: 17 }}>Add Movie to Global Catalog</h2>
              <p style={{ margin: '4px 0 0', fontSize: 12, color: 'var(--text-secondary)' }}>
                Movies are city-independent: once added (or reused from below), schedule them on any screen in Guwahati, Hyderabad, or Mumbai.
              </p>
            </div>
            <div className="form-grid">
              <div>
                <label className="field-label">Title</label>
                <input
                  className="input"
                  placeholder="e.g. Pushpa 2 or Inception"
                  value={movieForm.title}
                  onChange={(e) => setMovieForm({ ...movieForm, title: e.target.value })}
                  required
                />
              </div>
              <div>
                <label className="field-label">Language</label>
                <input
                  className="input"
                  value={movieForm.language}
                  onChange={(e) => setMovieForm({ ...movieForm, language: e.target.value })}
                  required
                />
              </div>
              <div>
                <label className="field-label">Genre</label>
                <input
                  className="input"
                  value={movieForm.genre}
                  onChange={(e) => setMovieForm({ ...movieForm, genre: e.target.value })}
                  required
                />
              </div>
              <div>
                <label className="field-label">Duration (mins)</label>
                <input
                  className="input"
                  type="number"
                  min={1}
                  max={600}
                  value={movieForm.durationMins}
                  onChange={(e) => setMovieForm({ ...movieForm, durationMins: e.target.value })}
                  required
                />
              </div>
              <div>
                <label className="field-label">Release Date</label>
                <input
                  className="input"
                  type="date"
                  value={movieForm.releaseDate}
                  onChange={(e) => setMovieForm({ ...movieForm, releaseDate: e.target.value })}
                  required
                />
              </div>
              <div style={{ display: 'flex', alignItems: 'flex-end' }}>
                <button type="submit" className="btn btn-primary" disabled={submitting}>
                  <Plus size={14} /> Add Movie
                </button>
              </div>
            </div>
          </form>

          <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
            <h2 style={{ margin: 0, fontFamily: 'var(--font-display)', fontSize: 17 }}>
              Global Movies Library ({movies.length})
            </h2>
            <div className="admin-cards-grid">
              {movies.map((m) => (
                <div key={m.id} className="admin-item-card">
                  <div>
                    <div style={{ fontWeight: 600, fontSize: 15 }}>{m.title}</div>
                    <div style={{ fontSize: 12, color: 'var(--text-secondary)', marginTop: 4 }}>
                      {m.language} · {m.genre} · <span className="mono">{m.durationMins}m</span>
                    </div>
                    <div className="mono" style={{ fontSize: 11, color: 'var(--text-muted)', marginTop: 2 }}>
                      Movie #{m.id} · Released {m.releaseDate}
                    </div>
                  </div>
                  <button
                    type="button"
                    className="btn btn-sm"
                    onClick={() => {
                      setShowForm((s) => ({ ...s, movieId: String(m.id) }));
                      setSubTab('shows');
                    }}
                  >
                    Schedule This Movie <ArrowRight size={12} />
                  </button>
                </div>
              ))}
            </div>
          </div>
        </div>
      )}

      {/* TAB 4: SCHEDULE SHOW (OVERLAP-AWARE) */}
      {subTab === 'shows' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          {lastScheduledShow && (
            <div className="success-banner">
              <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                <CheckCircle2 size={18} />
                <span>
                  Show <strong>#{lastScheduledShow.show.id}</strong> ({lastScheduledShow.show.movieTitle}) is live with seats allocated!
                </span>
              </div>
              <button
                type="button"
                className="btn btn-primary btn-sm"
                onClick={() => onJumpToExplore(lastScheduledShow.cityId, lastScheduledShow.utcDate)}
              >
                Open in Explore Shows <ArrowRight size={13} />
              </button>
            </div>
          )}

          <form className="card" onSubmit={handleCreateShow} style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
            <h2 style={{ margin: 0, fontFamily: 'var(--font-display)', fontSize: 17 }}>
              Schedule Show & Allocate Tiered Seats
            </h2>

            <div className="form-grid">
              <div>
                <label className="field-label">1. City</label>
                <select className="select" value={studioCityId} onChange={(e) => setStudioCityId(e.target.value)}>
                  {cities.map((c) => (
                    <option key={c.id} value={String(c.id)}>{c.name} ({c.state})</option>
                  ))}
                </select>
              </div>
              <div>
                <label className="field-label">2. Theatre</label>
                <select className="select" value={studioTheatreId} onChange={(e) => setStudioTheatreId(e.target.value)}>
                  {theatres.length === 0 && <option value="">Add a theatre first</option>}
                  {theatres.map((t) => (
                    <option key={t.id} value={String(t.id)}>{t.name}</option>
                  ))}
                </select>
              </div>
              <div>
                <label className="field-label">3. Screen</label>
                <select className="select" value={studioScreenId} onChange={(e) => setStudioScreenId(e.target.value)}>
                  {screens.length === 0 && <option value="">Add a screen first</option>}
                  {screens.map((sc) => (
                    <option key={sc.id} value={String(sc.id)}>{sc.name} ({sc.totalSeats} seats)</option>
                  ))}
                </select>
              </div>
              <div>
                <label className="field-label">4. Movie (Global Catalog)</label>
                <select className="select" value={showForm.movieId} onChange={(e) => setShowForm({ ...showForm, movieId: e.target.value })}>
                  {movies.map((m) => (
                    <option key={m.id} value={String(m.id)}>{m.title} ({m.durationMins} mins)</option>
                  ))}
                </select>
              </div>
            </div>

            <div className="form-grid">
              <div>
                <label className="field-label">Start Time (UTC)</label>
                <input
                  className="input"
                  type="datetime-local"
                  value={showForm.startTimeUtc}
                  onChange={(e) => setShowForm({ ...showForm, startTimeUtc: e.target.value })}
                  required
                />
              </div>
              <div>
                <label className="field-label">Regular Price (₹)</label>
                <input
                  className="input"
                  type="number"
                  step="0.01"
                  value={showForm.regularPrice}
                  onChange={(e) => setShowForm({ ...showForm, regularPrice: e.target.value })}
                  required
                />
              </div>
              <div>
                <label className="field-label">Premium Price (₹)</label>
                <input
                  className="input"
                  type="number"
                  step="0.01"
                  value={showForm.premiumPrice}
                  onChange={(e) => setShowForm({ ...showForm, premiumPrice: e.target.value })}
                  required
                />
              </div>
              <div>
                <label className="field-label">Recliner Price (₹)</label>
                <input
                  className="input"
                  type="number"
                  step="0.01"
                  value={showForm.reclinerPrice}
                  onChange={(e) => setShowForm({ ...showForm, reclinerPrice: e.target.value })}
                  required
                />
              </div>
            </div>

            {plannedWindow && (
              <div className="summary-line" style={{ fontSize: 12 }}>
                <span>Computed Show Window (Start + {activeMovie.durationMins} mins)</span>
                <span className="mono" style={{ color: 'var(--text-primary)' }}>
                  {formatUtcWindow(plannedWindow.startIso, plannedWindow.endIso)}
                </span>
              </div>
            )}

            {plannedWindow?.overlapping.length > 0 && (
              <div className="warning-banner">
                <AlertTriangle size={18} style={{ flexShrink: 0, marginTop: 1 }} />
                <div>
                  <strong>Overlap Detected on This Screen:</strong> This window overlaps{' '}
                  {plannedWindow.overlapping.map((s) => `"${s.movieTitle}" (${formatUtcWindow(s.startTime, s.endTime)})`).join(', ')}.
                  Submitting will trigger backend guard <span className="mono">409 SHOW_TIME_OVERLAP</span> — pick a non-overlapping slot or another screen!
                </div>
              </div>
            )}

            <div>
              <button
                type="submit"
                className="btn btn-primary"
                disabled={submitting || !studioScreenId || !showForm.movieId}
              >
                Schedule Show & Allocate Seats
              </button>
            </div>
          </form>

          {/* Existing Screen Schedule Timeline */}
          <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
            <h2 style={{ margin: 0, fontFamily: 'var(--font-display)', fontSize: 16 }}>
              Active Schedule for Selected Screen ({screenShows.length} upcoming show{screenShows.length === 1 ? '' : 's'})
            </h2>
            <p style={{ margin: 0, fontSize: 12, color: 'var(--text-secondary)' }}>
              Shows on the <strong>same physical screen</strong> cannot overlap; scheduling on a <strong>different screen</strong> or back-to-back right at <span className="mono">endTime</span> succeeds.
            </p>
            {screenShows.length === 0 ? (
              <div style={{ fontSize: 13, color: 'var(--text-muted)' }}>
                No upcoming shows on this screen yet — any future start time is free.
              </div>
            ) : (
              <div className="timeline-list">
                {screenShows.map((s) => {
                  const isConflict = plannedWindow?.overlapping.some((o) => o.id === s.id);
                  return (
                    <div key={s.id} className={`timeline-row ${isConflict ? 'conflict' : ''}`}>
                      <div>
                        <strong>{s.movieTitle}</strong>{' '}
                        <span className="mono" style={{ fontSize: 11, color: 'var(--text-muted)' }}>
                          (Show #{s.id})
                        </span>
                      </div>
                      <span className="mono" style={{ fontSize: 12, color: isConflict ? '#fda4af' : '#6ee7b7' }}>
                        {formatUtcWindow(s.startTime, s.endTime)}
                      </span>
                    </div>
                  );
                })}
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
