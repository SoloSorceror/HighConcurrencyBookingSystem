import { useEffect, useMemo, useState } from 'react';
import { Calendar, Clock, Film, MapPin, RefreshCw, Sparkles } from 'lucide-react';
import { getMovies, getShows, getTheatres } from '../api/client.js';

function utcDateFromOffset(days) {
  return new Date(Date.now() + days * 86400000).toISOString().slice(0, 10);
}

function formatUtcLabel(offsetDays) {
  if (offsetDays === 0) return 'Today (UTC)';
  if (offsetDays === 1) return 'Tomorrow (+1d UTC)';
  return `+${offsetDays}d UTC`;
}

function formatShowTime(isoString) {
  const d = new Date(isoString);
  return {
    utc: d.toISOString().slice(11, 16) + ' UTC',
    local: d.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
  };
}

export function ShowExplorer({ cityId, cityName, initialDate, onSelectShow, onNotify }) {
  const [selectedDate, setSelectedDate] = useState(() => initialDate || utcDateFromOffset(1));
  const [movies, setMovies] = useState([]);
  const [theatres, setTheatres] = useState([]);
  const [shows, setShows] = useState([]);
  const [selectedMovieId, setSelectedMovieId] = useState('');
  const [selectedTheatreId, setSelectedTheatreId] = useState('');
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    if (initialDate) {
      setSelectedDate(initialDate);
    }
  }, [initialDate]);

  async function refreshCatalog(activeCityId = cityId, date = selectedDate, movieId = selectedMovieId, theatreId = selectedTheatreId) {
    if (!activeCityId) return;
    setLoading(true);
    try {
      const [movieList, theatreList, showList] = await Promise.all([
        getMovies(activeCityId),
        getTheatres(activeCityId),
        getShows({
          cityId: activeCityId,
          date,
          movieId: movieId || undefined,
          theatreId: theatreId || undefined
        })
      ]);
      setMovies(movieList || []);
      setTheatres(theatreList || []);
      setShows(showList || []);
    } catch (err) {
      onNotify('error', err.message, err.errorCode);
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    setSelectedMovieId('');
    setSelectedTheatreId('');
  }, [cityId]);

  useEffect(() => {
    refreshCatalog(cityId, selectedDate, selectedMovieId, selectedTheatreId);
  }, [cityId, selectedDate, selectedMovieId, selectedTheatreId]);

  const showsByTheatre = useMemo(() => {
    const theatreMap = new Map(theatres.map((t) => [t.id, t]));
    const grouped = new Map();
    for (const show of shows) {
      if (!grouped.has(show.theatreId)) {
        grouped.set(show.theatreId, {
          theatreId: show.theatreId,
          theatreName: show.theatreName,
          address: theatreMap.get(show.theatreId)?.address || '',
          items: []
        });
      }
      grouped.get(show.theatreId).items.push(show);
    }
    return Array.from(grouped.values());
  }, [shows, theatres]);

  return (
    <div>
      <section className="hero-banner">
        <div>
          <span className="hero-kicker">
            <Sparkles size={12} />
            Redis Lua Locks + MySQL CAS Fallback
          </span>
          <h1 className="hero-title">Now Showing in {cityName || 'Your City'}</h1>
          <p className="hero-sub">
            Pick a movie and showtime below to reserve seats with atomic multi-seat holds, live countdown checkout, and instant email confirmation.
          </p>
        </div>
        <button
          type="button"
          className="btn"
          onClick={() => refreshCatalog()}
          disabled={loading}
        >
          <RefreshCw size={14} />
          {loading ? 'Refreshing...' : 'Refresh Showtimes'}
        </button>
      </section>

      <section className="filter-bar">
        <div className="filter-row">
          {[0, 1, 2, 3].map((offset) => {
            const iso = utcDateFromOffset(offset);
            return (
              <button
                key={offset}
                type="button"
                className={`pill ${selectedDate === iso ? 'active' : ''}`}
                onClick={() => setSelectedDate(iso)}
              >
                {formatUtcLabel(offset)} · {iso.slice(5)}
              </button>
            );
          })}

          <label style={{ display: 'inline-flex', alignItems: 'center', gap: 6, marginLeft: 4 }}>
            <Calendar size={14} color="#94a3b8" />
            <input
              type="date"
              className="input"
              style={{ width: 'auto', padding: '6px 10px' }}
              value={selectedDate}
              onChange={(e) => e.target.value && setSelectedDate(e.target.value)}
            />
          </label>

          <select
            className="select"
            style={{ width: 'auto', minWidth: 200, padding: '7px 12px', marginLeft: 'auto' }}
            value={selectedTheatreId}
            onChange={(e) => setSelectedTheatreId(e.target.value)}
            aria-label="Filter by theatre"
          >
            <option value="">All Theatres ({theatres.length})</option>
            {theatres.map((t) => (
              <option key={t.id} value={String(t.id)}>
                {t.name}
              </option>
            ))}
          </select>
        </div>

        <div className="filter-row">
          <button
            type="button"
            className={`pill ${selectedMovieId === '' ? 'active' : ''}`}
            onClick={() => setSelectedMovieId('')}
          >
            All Movies ({movies.length})
          </button>
          {movies.map((m) => (
            <button
              key={m.id}
              type="button"
              className={`pill ${String(selectedMovieId) === String(m.id) ? 'active' : ''}`}
              onClick={() => setSelectedMovieId(String(m.id))}
            >
              {m.title}
            </button>
          ))}
        </div>
      </section>

      {movies.length > 0 && (
        <section className="movies-strip">
          {movies.map((m, idx) => {
            const isSel = String(selectedMovieId) === String(m.id);
            return (
              <article
                key={m.id}
                className={`movie-card ${isSel ? 'selected' : ''}`}
                onClick={() => setSelectedMovieId(isSel ? '' : String(m.id))}
              >
                <div className={`movie-poster ${idx % 2 === 1 ? 'alt' : ''}`}>
                  <span className="movie-genre-tag">{m.genre}</span>
                  <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', fontSize: 12, color: '#cbd5e1' }}>
                    <span>{m.language}</span>
                    <span className="mono">{m.durationMins} mins</span>
                  </div>
                </div>
                <div className="movie-body">
                  <h3 className="movie-title">{m.title}</h3>
                  <div className="movie-meta">
                    <span style={{ display: 'inline-flex', alignItems: 'center', gap: 4 }}>
                      <Film size={13} /> Released {m.releaseDate}
                    </span>
                  </div>
                </div>
              </article>
            );
          })}
        </section>
      )}

      {showsByTheatre.length === 0 ? (
        <div className="empty-state">
          <p style={{ margin: '0 0 10px', fontSize: 15, color: 'var(--text-primary)' }}>
            No active shows on <span className="mono">{selectedDate}</span> in {cityName || 'this city'}.
          </p>
          <p style={{ margin: '0 0 16px', fontSize: 13 }}>
            Seeded shows are scheduled at <strong>+1d UTC</strong> and <strong>+2d UTC</strong>. Try picking another UTC date pill above.
          </p>
          <button type="button" className="btn btn-primary btn-sm" onClick={() => setSelectedDate(utcDateFromOffset(1))}>
            Jump to +1d UTC
          </button>
        </div>
      ) : (
        <section className="theatre-list">
          {showsByTheatre.map((group) => (
            <div key={group.theatreId} className="theatre-card">
              <div className="theatre-header">
                <div>
                  <h3 className="theatre-name">{group.theatreName}</h3>
                  {group.address && (
                    <div className="theatre-addr">
                      <MapPin size={12} style={{ verticalAlign: 'middle', marginRight: 4 }} />
                      {group.address}
                    </div>
                  )}
                </div>
                <span className="mono" style={{ fontSize: 11, color: 'var(--text-muted)' }}>
                  {group.items.length} showtime(s)
                </span>
              </div>

              <div className="showtime-grid">
                {group.items.map((show) => {
                  const times = formatShowTime(show.startTime);
                  return (
                    <button
                      key={show.id}
                      type="button"
                      className="showtime-slot"
                      onClick={() => onSelectShow(show)}
                    >
                      <span className="showtime-time">
                        <Clock size={12} style={{ verticalAlign: 'middle', marginRight: 4 }} />
                        {times.local}
                      </span>
                      <span className="showtime-movie">{show.movieTitle}</span>
                      <span className="showtime-screen">
                        {show.screenName} · {times.utc}
                      </span>
                    </button>
                  );
                })}
              </div>
            </div>
          ))}
        </section>
      )}
    </div>
  );
}
