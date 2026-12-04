import { useEffect, useMemo, useState } from 'react';
import {
  ArrowLeft,
  CheckCircle2,
  ChevronDown,
  ChevronUp,
  Clock,
  CreditCard,
  Lock,
  Mail,
  RefreshCw,
  Ticket,
  Unlock
} from 'lucide-react';
import {
  generateIdempotencyKey,
  getBookingById,
  getSeatMap,
  holdSeats,
  payBooking,
  releaseBooking
} from '../api/client.js';
import { useAuth } from '../context/AuthContext.jsx';

function formatCountdown(targetIso, nowMs) {
  if (!targetIso) return '--:--';
  const diffSec = Math.max(0, Math.floor((new Date(targetIso).getTime() - nowMs) / 1000));
  const mins = Math.floor(diffSec / 60);
  const secs = diffSec % 60;
  return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
}

export function SeatBookingView({
  show,
  initialBooking,
  onBack,
  onOpenAuth,
  onOpenTickets,
  onNotify,
  mailpitUrl
}) {
  const { isAuthenticated } = useAuth();
  const [seatMap, setSeatMap] = useState(null);
  const [selectedIds, setSelectedIds] = useState([]);
  const [holdKey, setHoldKey] = useState(() => generateIdempotencyKey('hold'));
  const [showAdvancedHold, setShowAdvancedHold] = useState(false);

  const [activeBooking, setActiveBooking] = useState(initialBooking || null);
  const [provider, setProvider] = useState('MOCK_UPI');
  const [testScenario, setTestScenario] = useState('SUCCESS');
  const [payKey, setPayKey] = useState(() => generateIdempotencyKey('pay'));
  const [showAdvancedPay, setShowAdvancedPay] = useState(false);

  const [loadingMap, setLoadingMap] = useState(false);
  const [submittingHold, setSubmittingHold] = useState(false);
  const [submittingPay, setSubmittingPay] = useState(false);
  const [submittingRelease, setSubmittingRelease] = useState(false);
  const [nowMs, setNowMs] = useState(() => Date.now());

  const showId = show?.id || initialBooking?.showId;

  async function refreshSeatMap() {
    if (!showId) return;
    setLoadingMap(true);
    try {
      const map = await getSeatMap(showId);
      setSeatMap(map);
      setSelectedIds((prev) =>
        prev.filter((id) => map.seats?.some((s) => s.showSeatId === id && s.status === 'AVAILABLE'))
      );
    } catch (err) {
      onNotify('error', err.message, err.errorCode);
    } finally {
      setLoadingMap(false);
    }
  }

  useEffect(() => {
    refreshSeatMap();
  }, [showId]);

  useEffect(() => {
    if (initialBooking) {
      setActiveBooking(initialBooking);
    }
  }, [initialBooking]);

  useEffect(() => {
    if (activeBooking?.status !== 'PENDING_PAYMENT') return undefined;
    const timer = setInterval(() => setNowMs(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [activeBooking?.status]);

  const groupedByRow = useMemo(() => {
    if (!seatMap?.seats) return [];
    const rows = [];
    const byLabel = new Map();
    for (const s of seatMap.seats) {
      if (!byLabel.has(s.rowLabel)) {
        const entry = { rowLabel: s.rowLabel, seatType: s.seatType, price: s.price, seats: [] };
        byLabel.set(s.rowLabel, entry);
        rows.push(entry);
      }
      byLabel.get(s.rowLabel).seats.push(s);
    }
    return rows;
  }, [seatMap]);

  const selectedSeats = useMemo(() => {
    if (!seatMap?.seats) return [];
    const set = new Set(selectedIds);
    return seatMap.seats.filter((s) => set.has(s.showSeatId));
  }, [seatMap, selectedIds]);

  const selectedTotal = useMemo(
    () => selectedSeats.reduce((sum, s) => sum + Number(s.price || 0), 0),
    [selectedSeats]
  );

  function toggleSeat(seat) {
    if (seat.status !== 'AVAILABLE') return;
    setSelectedIds((prev) => {
      if (prev.includes(seat.showSeatId)) {
        return prev.filter((id) => id !== seat.showSeatId);
      }
      if (prev.length >= 10) {
        onNotify('info', 'Maximum 10 seats can be held in a single booking.');
        return prev;
      }
      return [...prev, seat.showSeatId];
    });
  }

  async function handleHold() {
    if (!isAuthenticated) {
      onNotify('info', 'Please sign in to lock seats.');
      onOpenAuth();
      return;
    }
    if (selectedIds.length === 0) return;

    setSubmittingHold(true);
    try {
      const res = await holdSeats({ showId, showSeatIds: selectedIds }, holdKey);
      setActiveBooking(res);
      setPayKey(generateIdempotencyKey('pay'));
      setSelectedIds([]);
      onNotify('success', `Seats locked! Booking ${res.bookingCode} is awaiting payment.`);
      await refreshSeatMap();
    } catch (err) {
      onNotify('error', err.message, err.errorCode);
      await refreshSeatMap();
    } finally {
      setSubmittingHold(false);
    }
  }

  async function handlePay() {
    if (!activeBooking) return;
    setSubmittingPay(true);
    try {
      const res = await payBooking(activeBooking.bookingId, { provider, testScenario }, payKey);
      setActiveBooking(res);
      onNotify('success', `Ticket confirmed! Booking ${res.bookingCode}`);
      await refreshSeatMap();
    } catch (err) {
      onNotify('error', err.message, err.errorCode);
      try {
        const latest = await getBookingById(activeBooking.bookingId);
        setActiveBooking(latest);
      } catch {
        // ignore secondary sync failure
      }
      await refreshSeatMap();
    } finally {
      setSubmittingPay(false);
    }
  }

  async function handleRelease() {
    if (!activeBooking) return;
    setSubmittingRelease(true);
    try {
      await releaseBooking(activeBooking.bookingId);
      onNotify('info', `Hold ${activeBooking.bookingCode} released. Seats are free again.`);
      setActiveBooking(null);
      setHoldKey(generateIdempotencyKey('hold'));
      await refreshSeatMap();
    } catch (err) {
      onNotify('error', err.message, err.errorCode);
    } finally {
      setSubmittingRelease(false);
    }
  }

  let lastTier = null;

  return (
    <div>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12, marginBottom: 18, flexWrap: 'wrap' }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
          <button type="button" className="btn btn-sm" onClick={onBack}>
            <ArrowLeft size={14} /> Back to Shows
          </button>
          <div>
            <h2 style={{ margin: 0, fontFamily: 'var(--font-display)', fontSize: 21 }}>
              {seatMap?.movieTitle || show?.movieTitle || `Show #${showId}`}
            </h2>
            <div style={{ fontSize: 13, color: 'var(--text-secondary)' }}>
              {show ? `${show.theatreName} · ${show.screenName}` : `Show #${showId}`}
              {seatMap?.startTime && ` · ${new Date(seatMap.startTime).toLocaleString()}`}
            </div>
          </div>
        </div>

        <button type="button" className="btn btn-sm" onClick={refreshSeatMap} disabled={loadingMap}>
          <RefreshCw size={14} /> {loadingMap ? 'Syncing...' : 'Refresh Seats'}
        </button>
      </div>

      <div className="booking-layout">
        {/* Left: Cinema Seat Grid */}
        <div className="card">
          <div className="cinema-screen-wrap">
            <div className="cinema-screen-arc" />
            <div className="cinema-screen-label">ALL EYES THIS WAY · SCREEN</div>
          </div>

          <div className="seat-legend">
            <span className="legend-item">
              <span className="legend-swatch" style={{ background: 'rgba(16,185,129,0.2)', borderColor: '#10b981' }} />
              Available
            </span>
            <span className="legend-item">
              <span className="legend-swatch" style={{ background: 'var(--crimson)', borderColor: '#fb7185' }} />
              Selected ({selectedIds.length}/10)
            </span>
            <span className="legend-item">
              <span className="legend-swatch" style={{ background: 'var(--amber-soft)', borderColor: '#f59e0b' }} />
              Held (Redis Lock)
            </span>
            <span className="legend-item">
              <span className="legend-swatch" style={{ background: '#1e293b', borderColor: '#334155' }} />
              Booked
            </span>
          </div>

          <div className="seat-grid-rows">
            {groupedByRow.map((row) => {
              const showTierHeader = row.seatType !== lastTier;
              lastTier = row.seatType;
              const mid = Math.ceil(row.seats.length / 2);

              return (
                <div key={row.rowLabel}>
                  {showTierHeader && (
                    <div className="seat-tier-header">
                      <span>{row.seatType}</span>
                      <span>₹{Number(row.price).toFixed(2)}</span>
                    </div>
                  )}
                  <div className="seat-row-line" style={{ marginTop: showTierHeader ? 8 : 2 }}>
                    <span className="seat-row-tag">{row.rowLabel}</span>
                    <div className="seat-row-cluster">
                      {row.seats.map((seat, idx) => {
                        const isSelected = selectedIds.includes(seat.showSeatId);
                        const stateCls = isSelected ? 'selected' : seat.status.toLowerCase();
                        return (
                          <span key={seat.showSeatId} style={{ display: 'inline-flex', alignItems: 'center' }}>
                            {idx === mid && row.seats.length >= 6 && <span className="seat-aisle" />}
                            <button
                              type="button"
                              className={`seat-tile ${stateCls}`}
                              disabled={seat.status !== 'AVAILABLE'}
                              onClick={() => toggleSeat(seat)}
                              title={`${seat.rowLabel}${seat.seatNumber} · ${seat.seatType} · ₹${seat.price} · ${seat.status}`}
                            >
                              {seat.rowLabel}{seat.seatNumber}
                            </button>
                          </span>
                        );
                      })}
                    </div>
                  </div>
                </div>
              );
            })}
          </div>
        </div>

        {/* Right: Checkout / Active Hold / Confirmation */}
        <div className="checkout-sticky">
          {!activeBooking && (
            <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                <h3 style={{ margin: 0, fontFamily: 'var(--font-display)', fontSize: 18 }}>
                  Seat Summary
                </h3>
                <span className="mono" style={{ fontSize: 12, color: 'var(--text-muted)' }}>
                  Max 10 / hold
                </span>
              </div>

              {selectedSeats.length === 0 ? (
                <p style={{ margin: 0, fontSize: 13, color: 'var(--text-secondary)' }}>
                  Tap available green seats in the auditorium map to lock them atomically for checkout.
                </p>
              ) : (
                <>
                  <div className="seat-chip-list">
                    {selectedSeats.map((s) => (
                      <span key={s.showSeatId} className="seat-chip">
                        {s.rowLabel}{s.seatNumber} ({s.seatType}) · ₹{Number(s.price).toFixed(0)}
                      </span>
                    ))}
                  </div>
                  <hr className="divider" />
                  <div className="summary-line">
                    <span>Selected ({selectedSeats.length} seats)</span>
                    <span className="summary-total">₹{selectedTotal.toFixed(2)}</span>
                  </div>
                </>
              )}

              <div>
                <button
                  type="button"
                  className="btn btn-ghost btn-sm"
                  onClick={() => setShowAdvancedHold((v) => !v)}
                  style={{ padding: '4px 8px' }}
                >
                  {showAdvancedHold ? <ChevronUp size={14} /> : <ChevronDown size={14} />}
                  Idempotency Options
                </button>
                {showAdvancedHold && (
                  <div className="collapsible-box" style={{ marginTop: 8 }}>
                    <label className="field-label" style={{ marginBottom: 2 }}>Hold Idempotency-Key</label>
                    <div style={{ display: 'flex', gap: 8 }}>
                      <input
                        className="input mono"
                        value={holdKey}
                        onChange={(e) => setHoldKey(e.target.value)}
                      />
                      <button
                        type="button"
                        className="btn btn-sm"
                        onClick={() => setHoldKey(generateIdempotencyKey('hold'))}
                      >
                        Regen
                      </button>
                    </div>
                  </div>
                )}
              </div>

              <button
                type="button"
                className="btn btn-primary"
                disabled={submittingHold || selectedSeats.length === 0}
                onClick={handleHold}
              >
                <Lock size={15} />
                {submittingHold
                  ? 'Locking in Redis...'
                  : isAuthenticated
                    ? `Lock ${selectedSeats.length || ''} Seat${selectedSeats.length === 1 ? '' : 's'}`
                    : 'Sign In & Lock Seats'}
              </button>
            </div>
          )}

          {activeBooking && activeBooking.status === 'PENDING_PAYMENT' && (
            <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                <span className="status-badge PENDING_PAYMENT">HOLD ACTIVE</span>
                <span className="mono" style={{ fontSize: 12, color: 'var(--text-secondary)' }}>
                  {activeBooking.bookingCode}
                </span>
              </div>

              <div className="countdown-box">
                <div style={{ display: 'flex', alignItems: 'center', gap: 8, fontSize: 13 }}>
                  <Clock size={16} />
                  <span>Complete payment within</span>
                </div>
                <span className="countdown-time">{formatCountdown(activeBooking.uiExpiresAt, nowMs)}</span>
              </div>

              <div className="seat-chip-list">
                {(activeBooking.seats || []).map((s) => (
                  <span key={s.showSeatId} className="seat-chip">
                    Seat #{s.showSeatId} · ₹{Number(s.price).toFixed(0)}
                  </span>
                ))}
              </div>

              <div className="summary-line">
                <span>Payable Amount</span>
                <span className="summary-total">₹{Number(activeBooking.totalAmount).toFixed(2)}</span>
              </div>

              <hr className="divider" />

              <div>
                <label className="field-label">Payment Method</label>
                <select className="select" value={provider} onChange={(e) => setProvider(e.target.value)}>
                  <option value="MOCK_UPI">UPI (Mock Gateway)</option>
                  <option value="MOCK_CARD">Credit / Debit Card (Mock Gateway)</option>
                </select>
              </div>

              <div>
                <button
                  type="button"
                  className="btn btn-ghost btn-sm"
                  onClick={() => setShowAdvancedPay((v) => !v)}
                  style={{ padding: '4px 8px' }}
                >
                  {showAdvancedPay ? <ChevronUp size={14} /> : <ChevronDown size={14} />}
                  Gateway Chaos / Idempotency Lab
                </button>
                {showAdvancedPay && (
                  <div className="collapsible-box" style={{ marginTop: 8 }}>
                    <div>
                      <label className="field-label" style={{ marginBottom: 2 }}>Mock Gateway Scenario</label>
                      <select className="select" value={testScenario} onChange={(e) => setTestScenario(e.target.value)}>
                        <option value="SUCCESS">SUCCESS (Immediate Confirm)</option>
                        <option value="DECLINE">DECLINE (402 + Retryable Hold)</option>
                        <option value="SLOW_SUCCESS">SLOW_SUCCESS (3s Latency)</option>
                        <option value="CRASH_AFTER_CHARGE">CRASH_AFTER_CHARGE (502 -&gt; Reconciler)</option>
                        <option value="REFUND_FAIL_ONCE">REFUND_FAIL_ONCE (Retry on Cancel)</option>
                      </select>
                    </div>
                    <div>
                      <label className="field-label" style={{ marginBottom: 2 }}>Pay Idempotency-Key</label>
                      <div style={{ display: 'flex', gap: 8 }}>
                        <input
                          className="input mono"
                          value={payKey}
                          onChange={(e) => setPayKey(e.target.value)}
                        />
                        <button
                          type="button"
                          className="btn btn-sm"
                          onClick={() => setPayKey(generateIdempotencyKey('pay'))}
                        >
                          New
                        </button>
                      </div>
                    </div>
                  </div>
                )}
              </div>

              <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                <button
                  type="button"
                  className="btn btn-primary"
                  disabled={submittingPay || submittingRelease}
                  onClick={handlePay}
                >
                  <CreditCard size={15} />
                  {submittingPay ? 'Processing Payment...' : `Pay ₹${Number(activeBooking.totalAmount).toFixed(2)}`}
                </button>

                <button
                  type="button"
                  className="btn btn-danger-outline"
                  disabled={submittingPay || submittingRelease}
                  onClick={handleRelease}
                >
                  <Unlock size={15} />
                  {submittingRelease ? 'Releasing...' : 'Release Hold & Pick Different Seats'}
                </button>
              </div>
            </div>
          )}

          {activeBooking && activeBooking.status !== 'PENDING_PAYMENT' && (
            <div className="ticket-stub">
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                <span style={{ display: 'inline-flex', alignItems: 'center', gap: 6, fontWeight: 700, color: '#6ee7b7' }}>
                  <CheckCircle2 size={18} />
                  {activeBooking.status === 'CONFIRMED' ? 'Booking Confirmed' : activeBooking.status}
                </span>
                <span className={`status-badge ${activeBooking.status}`}>{activeBooking.status}</span>
              </div>

              <div className="ticket-perforation" />

              <div className="summary-line">
                <span>Booking Code</span>
                <strong className="mono" style={{ color: 'var(--text-primary)' }}>{activeBooking.bookingCode}</strong>
              </div>
              <div className="summary-line">
                <span>Total Paid</span>
                <strong style={{ color: 'var(--text-primary)' }}>₹{Number(activeBooking.totalAmount).toFixed(2)}</strong>
              </div>
              <div className="summary-line">
                <span>Seats</span>
                <span className="mono">{(activeBooking.seats || []).map((s) => `#${s.showSeatId}`).join(', ')}</span>
              </div>
              {activeBooking.payments?.length > 0 && (
                <div className="summary-line">
                  <span>Gateway Ref</span>
                  <span className="mono" style={{ fontSize: 11 }}>
                    {activeBooking.payments[activeBooking.payments.length - 1].gatewayRef ||
                      activeBooking.payments[activeBooking.payments.length - 1].refundRef ||
                      '—'}
                  </span>
                </div>
              )}

              <div className="ticket-perforation" />

              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 8 }}>
                <button type="button" className="btn btn-primary btn-sm" onClick={onOpenTickets}>
                  <Ticket size={14} /> My Tickets
                </button>
                <a href={mailpitUrl} target="_blank" rel="noreferrer" className="btn btn-sm">
                  <Mail size={14} /> Check Email
                </a>
              </div>
              <button
                type="button"
                className="btn btn-ghost btn-sm"
                onClick={() => {
                  setActiveBooking(null);
                  setHoldKey(generateIdempotencyKey('hold'));
                }}
              >
                Book More Seats for This Show
              </button>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
