import { useState } from 'react';
import { Eye, EyeOff, KeyRound, Sparkles, X } from 'lucide-react';
import { useAuth } from '../context/AuthContext.jsx';

export function AuthModal({ isOpen, onClose, onNotify }) {
  const { login, signup } = useAuth();
  const [mode, setMode] = useState('login');
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [submitting, setSubmitting] = useState(false);

  if (!isOpen) return null;

  async function handleSubmit(e) {
    e.preventDefault();
    setSubmitting(true);
    try {
      const res =
        mode === 'login'
          ? await login(email.trim(), password)
          : await signup(name.trim(), email.trim(), password);
      onNotify('success', `Welcome ${res.user.name} (${res.user.role})`);
      onClose();
    } catch (err) {
      onNotify('error', err.message, err.errorCode);
    } finally {
      setSubmitting(false);
    }
  }

  async function quickDemoLogin(demoEmail, demoPassword) {
    setSubmitting(true);
    try {
      const res = await login(demoEmail, demoPassword);
      onNotify('success', `Signed in as ${res.user.name} (${res.user.role})`);
      onClose();
    } catch (err) {
      onNotify('error', err.message, err.errorCode);
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal-card" onClick={(e) => e.stopPropagation()}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 14 }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
            <KeyRound size={18} color="#e11d48" />
            <h2 style={{ margin: 0, fontFamily: 'var(--font-display)', fontSize: 19 }}>
              {mode === 'login' ? 'Sign in to CineLock' : 'Create your account'}
            </h2>
          </div>
          <button type="button" className="btn btn-ghost btn-sm" onClick={onClose} style={{ border: 'none' }}>
            <X size={16} />
          </button>
        </div>

        <div className="modal-tabs">
          <button
            type="button"
            className={`modal-tab ${mode === 'login' ? 'active' : ''}`}
            onClick={() => setMode('login')}
          >
            Login
          </button>
          <button
            type="button"
            className={`modal-tab ${mode === 'signup' ? 'active' : ''}`}
            onClick={() => setMode('signup')}
          >
            Sign Up
          </button>
        </div>

        <form onSubmit={handleSubmit} style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
          {mode === 'signup' && (
            <div>
              <label className="field-label">Full Name</label>
              <input
                className="input"
                placeholder="e.g. Priya Sharma"
                value={name}
                onChange={(e) => setName(e.target.value)}
                required
                minLength={2}
              />
            </div>
          )}

          <div>
            <label className="field-label">Email Address</label>
            <input
              className="input"
              type="email"
              placeholder="you@example.com"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              required
            />
          </div>

          <div>
            <label className="field-label">Password</label>
            <div style={{ position: 'relative' }}>
              <input
                className="input"
                type={showPassword ? 'text' : 'password'}
                placeholder="Minimum 8 characters"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                required
                minLength={mode === 'signup' ? 8 : 1}
                style={{ paddingRight: 38 }}
              />
              <button
                type="button"
                onClick={() => setShowPassword((v) => !v)}
                style={{
                  position: 'absolute',
                  right: 8,
                  top: '50%',
                  transform: 'translateY(-50%)',
                  background: 'transparent',
                  border: 'none',
                  cursor: 'pointer',
                  color: 'var(--text-muted)'
                }}
                aria-label="Toggle password visibility"
              >
                {showPassword ? <EyeOff size={15} /> : <Eye size={15} />}
              </button>
            </div>
          </div>

          <button type="submit" className="btn btn-primary" disabled={submitting} style={{ marginTop: 4 }}>
            {submitting ? 'Please wait...' : mode === 'login' ? 'Sign In' : 'Create Account'}
          </button>
        </form>

        <hr className="divider" style={{ margin: '18px 0 14px' }} />

        <div>
          <div
            style={{
              display: 'flex',
              alignItems: 'center',
              gap: 6,
              fontSize: 12,
              color: 'var(--text-secondary)',
              marginBottom: 8
            }}
          >
            <Sparkles size={13} color="#f59e0b" />
            <span>Seeded Demo Accounts (One-Click)</span>
          </div>
          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 8 }}>
            <button
              type="button"
              className="btn btn-sm"
              disabled={submitting}
              onClick={() => quickDemoLogin('rahul@example.com', 'User@123')}
            >
              User: Rahul
            </button>
            <button
              type="button"
              className="btn btn-sm"
              disabled={submitting}
              onClick={() => quickDemoLogin('admin@ticketbooking.com', 'Admin@123')}
            >
              Admin Studio
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
