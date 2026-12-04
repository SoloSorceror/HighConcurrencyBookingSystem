import { useEffect, useMemo, useState } from 'react';
import { Clock, CreditCard, RefreshCw, Ticket, Unlock, XCircle } from 'lucide-react';
import { cancelBooking, getMyBookings, releaseBooking } from '../api/client.js';
import { useAuth } from '../context/AuthContext.jsx';

const STATUS_FILTERS = [
  'ALL',
  'CONFIRMED',
  'PENDING_PAYMENT',
  'CANCELLED',
  'RELEASED',
  'EXPIRED',
  'REFUNDED_LATE_PAYMENT'
];

export function MyBookingsView({ onOpenAuth, onResumeBooking, onNotify }) {
  const { isAuthenticated } = useAuth();
  const [bookings, setBookings] = useState([]);
  const [statusFilter, setStatusFilter] = useState('ALL');
  const [loading, setLoading] = useState(false);
  const [busyId, setBusyId] = useState(null);

  async function refreshBookings() {
    if (!isAuthenticated) {
      setBookings([]);
      return;
    }
    setLoading(true);
    try {
      const list = await getMyBookings();
      setBookings(list || []);
    } catch (err) {
      onNotify('error', err.message, err.errorCode);
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    refreshBookings();
  }, [isAuthenticated]);

  const filtered = useMemo(() => {
    if (statusFilter === 'ALL') return bookings;
    return bookings.filter((b) => b.status === statusFilter);
  }, [bookings, statusFilter]);

  async function handleCancel(booking) {
    setBusyId(booking.bookingId);
    try {
      const res = await cancelBooking(booking.bookingId);
      onNotify('success', `${booking.bookingCode}: ${res.message || 'Cancelled & refund initiated'}`);
      await refreshBookings();
    } catch (err) {
      onNotify('error', err.message, err.errorCode);
    } finally {
      setBusyId(null);
    }
  }

  async function handleRelease(booking) {
    setBusyId(booking.bookingId);
    try {
      await releaseBooking(booking.bookingId);
      onNotify('info', `Hold ${booking.bookingCode} released.`);
      await refreshBookings();
    } catch (err) {
      onNotify('error', err.message, err.errorCode);
    } finally {
      setBusyId(null);
    }
  }

  if (!isAuthenticated) {
    return (
      <div className="empty-state">
        <Ticket size={34} color="#e11d48" style={{ marginBottom: 10 }} />
        <h2 style={{ margin: '0 0 8px', fontFamily: 'var(--font-display)' }}>Sign in to view your tickets</h2>
        <p style={{ margin: '0 0 18px', fontSize: 14 }}>
          View active holds, digital tickets, gateway references, and instant self-service cancellations.
        </p>
        <button type="button" className="btn btn-primary" onClick={onOpenAuth}>
          Sign In / Create Account
        </button>
      </div>
    );
  }

  return (
    <div>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12, marginBottom: 16, flexWrap: 'wrap' }}>
        <div>
          <h1 style={{ margin: 0, fontFamily: 'var(--font-display)', fontSize: 24 }}>My Tickets & Holds</h1>
          <p style={{ margin: '4px 0 0', fontSize: 13, color: 'var(--text-secondary)' }}>
            Track holds, payment references, cancellations, and outbox email confirmations.
          </p>
        </div>
        <button type="button" className="btn btn-sm" onClick={refreshBookings} disabled={loading}>
          <RefreshCw size={14} /> {loading ? 'Refreshing...' : 'Refresh'}
        </button>
      </div>

      <div className="filter-row" style={{ marginBottom: 20 }}>
        {STATUS_FILTERS.map((st) => (
          <button
            key={st}
            type="button"
            className={`pill ${statusFilter === st ? 'active' : ''}`}
            onClick={() => setStatusFilter(st)}
          >
            {st}
          </button>
        ))}
      </div>

      {filtered.length === 0 ? (
        <div className="empty-state">
          <p style={{ margin: 0 }}>No bookings match filter <strong className="mono">{statusFilter}</strong>.</p>
        </div>
      ) : (
        <div className="bookings-grid">
          {filtered.map((b) => (
            <article key={b.bookingId} className="booking-card">
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8 }}>
                <div>
                  <span className="mono" style={{ fontSize: 14, fontWeight: 700 }}>{b.bookingCode}</span>
                  <div style={{ fontSize: 12, color: 'var(--text-muted)' }}>
                    Booking #{b.bookingId} · Show #{b.showId}
                  </div>
                </div>
                <span className={`status-badge ${b.status}`}>{b.status}</span>
              </div>

              <div className="seat-chip-list">
                {(b.seats || []).map((s) => (
                  <span key={s.showSeatId} className="seat-chip">
                    Seat #{s.showSeatId} · ₹{Number(s.price).toFixed(0)}
                  </span>
                ))}
              </div>

              <div className="summary-line">
                <span>Total Amount</span>
                <strong style={{ color: 'var(--text-primary)', fontSize: 16 }}>
                  ₹{Number(b.totalAmount).toFixed(2)}
                </strong>
              </div>

              <div className="summary-line" style={{ fontSize: 12 }}>
                <span style={{ display: 'inline-flex', alignItems: 'center', gap: 4 }}>
                  <Clock size={12} /> Created
                </span>
                <span>{new Date(b.createdAt).toLocaleString()}</span>
              </div>

              {b.payments?.length > 0 && (
                <div className="collapsible-box" style={{ padding: 8, gap: 4 }}>
                  {b.payments.map((p) => (
                    <div key={p.paymentId} className="summary-line" style={{ fontSize: 11 }}>
                      <span className="mono">{p.provider} · {p.status}</span>
                      <span className="mono">{p.refundRef || p.gatewayRef || 'Pending'}</span>
                    </div>
                  ))}
                </div>
              )}

              <div style={{ display: 'flex', gap: 8, marginTop: 4, flexWrap: 'wrap' }}>
                {b.status === 'PENDING_PAYMENT' && (
                  <>
                    <button
                      type="button"
                      className="btn btn-primary btn-sm"
                      disabled={busyId === b.bookingId}
                      onClick={() => onResumeBooking(b)}
                    >
                      <CreditCard size={13} /> Resume Payment
                    </button>
                    <button
                      type="button"
                      className="btn btn-danger-outline btn-sm"
                      disabled={busyId === b.bookingId}
                      onClick={() => handleRelease(b)}
                    >
                      <Unlock size={13} /> Release Hold
                    </button>
                  </>
                )}
                {b.status === 'CONFIRMED' && (
                  <button
                    type="button"
                    className="btn btn-danger-outline btn-sm"
                    disabled={busyId === b.bookingId}
                    onClick={() => handleCancel(b)}
                  >
                    <XCircle size={13} />
                    {busyId === b.bookingId ? 'Cancelling...' : 'Cancel & Refund'}
                  </button>
                )}
              </div>
            </article>
          ))}
        </div>
      )}
    </div>
  );
}
