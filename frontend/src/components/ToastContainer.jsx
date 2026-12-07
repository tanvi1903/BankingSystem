import { CheckCircle2, XCircle, AlertTriangle, Info, X } from 'lucide-react';

export default function ToastContainer({ toasts, onDismiss }) {
  if (!toasts || toasts.length === 0) return null;

  const iconFor = (type) => {
    if (type === 'success') return <CheckCircle2 size={18} color="var(--emerald)" />;
    if (type === 'error') return <XCircle size={18} color="var(--rose)" />;
    if (type === 'warning') return <AlertTriangle size={18} color="var(--amber)" />;
    return <Info size={18} color="var(--accent-blue)" />;
  };

  return (
    <div className="toast-stack" role="status" aria-live="polite">
      {toasts.map((t) => (
        <div key={t.id} className={`toast-item ${t.type || 'info'}`}>
          <div style={{ display: 'flex', alignItems: 'flex-start', gap: 10 }}>
            <div style={{ marginTop: 1 }}>{iconFor(t.type)}</div>
            <div>
              {t.title && <div style={{ fontWeight: 700, marginBottom: 2 }}>{t.title}</div>}
              <div style={{ color: 'var(--text-sub)', lineHeight: 1.4 }}>{t.message}</div>
            </div>
          </div>
          <button
            type="button"
            onClick={() => onDismiss(t.id)}
            style={{ background: 'transparent', border: 'none', color: 'var(--text-muted)', cursor: 'pointer', padding: 2 }}
            aria-label="Dismiss notification"
          >
            <X size={15} />
          </button>
        </div>
      ))}
    </div>
  );
}
