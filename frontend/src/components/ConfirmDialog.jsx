import { useState, useEffect } from 'react';
import { AlertTriangle, X } from 'lucide-react';

export default function ConfirmDialog({
  open,
  title,
  message,
  confirmLabel = 'Confirm',
  confirmVariant = 'primary',
  requireReason = false,
  reasonLabel = 'Reason',
  reasonPlaceholder = 'Enter reason...',
  loading = false,
  onConfirm,
  onCancel,
}) {
  const [reason, setReason] = useState('');

  useEffect(() => {
    if (open) setReason('');
  }, [open]);

  if (!open) return null;

  const btnClass =
    confirmVariant === 'rose'
      ? 'btn-rose'
      : confirmVariant === 'emerald'
      ? 'btn-emerald'
      : 'btn-primary';

  const handleConfirm = (e) => {
    e.preventDefault();
    if (requireReason && !reason.trim()) return;
    onConfirm(reason.trim());
  };

  return (
    <div className="modal-backdrop" onClick={loading ? undefined : onCancel}>
      <div className="modal-card" onClick={(e) => e.stopPropagation()}>
        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: 12 }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
            <AlertTriangle size={20} color={confirmVariant === 'rose' ? 'var(--rose)' : 'var(--amber)'} />
            <h3 style={{ margin: 0, fontSize: '1.08rem' }}>{title}</h3>
          </div>
          <button type="button" className="btn btn-secondary btn-sm" onClick={onCancel} disabled={loading}>
            <X size={15} />
          </button>
        </div>

        <p style={{ margin: '0 0 16px', color: 'var(--text-sub)', fontSize: '0.88rem', lineHeight: 1.5 }}>
          {message}
        </p>

        <form onSubmit={handleConfirm}>
          {requireReason && (
            <div className="form-group">
              <label className="field-label">{reasonLabel} *</label>
              <textarea
                className="textarea"
                rows={3}
                value={reason}
                onChange={(e) => setReason(e.target.value)}
                placeholder={reasonPlaceholder}
                required
              />
            </div>
          )}

          <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 10, marginTop: 18 }}>
            <button type="button" className="btn btn-secondary" onClick={onCancel} disabled={loading}>
              Cancel
            </button>
            <button
              type="submit"
              className={`btn ${btnClass}`}
              disabled={loading || (requireReason && !reason.trim())}
            >
              {loading && <span className="spinner" />}
              {confirmLabel}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
