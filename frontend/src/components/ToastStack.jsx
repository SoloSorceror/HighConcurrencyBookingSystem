import { AlertCircle, CheckCircle2, Info, X } from 'lucide-react';

export function ToastStack({ toasts, onDismiss }) {
  if (!toasts.length) return null;

  return (
    <div className="toast-stack" aria-live="polite">
      {toasts.map((t) => (
        <div key={t.id} className={`toast ${t.type || 'info'}`}>
          <div style={{ display: 'flex', gap: 10, alignItems: 'flex-start' }}>
            {t.type === 'success' && <CheckCircle2 size={18} color="#10b981" style={{ flexShrink: 0, marginTop: 1 }} />}
            {t.type === 'error' && <AlertCircle size={18} color="#e11d48" style={{ flexShrink: 0, marginTop: 1 }} />}
            {(!t.type || t.type === 'info') && <Info size={18} color="#38bdf8" style={{ flexShrink: 0, marginTop: 1 }} />}
            <div>
              {t.code && (
                <div className="mono" style={{ fontSize: 11, color: '#fda4af', marginBottom: 2 }}>
                  {t.code}
                </div>
              )}
              <div style={{ fontWeight: 500 }}>{t.message}</div>
            </div>
          </div>
          <button
            type="button"
            className="btn-ghost"
            onClick={() => onDismiss(t.id)}
            style={{ border: 'none', padding: 2, cursor: 'pointer' }}
            aria-label="Close notification"
          >
            <X size={15} />
          </button>
        </div>
      ))}
    </div>
  );
}
