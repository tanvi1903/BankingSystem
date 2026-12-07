import { useState, useEffect, useCallback } from 'react';
import { CheckCircle2, XCircle, Clock, ShieldCheck, RefreshCw, ChevronLeft, ChevronRight } from 'lucide-react';
import api, { extractErrorMessage, formatINR, formatDateTime } from '../../api/client';
import ConfirmDialog from '../../components/ConfirmDialog';

export default function AccountApprovalView({ notify, onApprovalChanged }) {
  const [statusFilter, setStatusFilter] = useState('PENDING');
  const [requests, setRequests] = useState([]);
  const [reqPage, setReqPage] = useState(0);
  const reqPageSize = 8;
  const [auditLogs, setAuditLogs] = useState([]);
  const [auditPage, setAuditPage] = useState(0);
  const [auditTotalPages, setAuditTotalPages] = useState(0);
  const [auditTotalElements, setAuditTotalElements] = useState(0);
  const auditPageSize = 8;
  const [loading, setLoading] = useState(false);

  const [confirmState, setConfirmState] = useState({ open: false });
  const [busy, setBusy] = useState(false);

  const loadApprovals = useCallback(async () => {
    setLoading(true);
    try {
      const [reqRes, auditRes] = await Promise.all([
        api.get('/account-requests', { params: { status: statusFilter } }),
        api.get('/admin/activity-logs', { params: { entityType: 'ACCOUNT_REQUEST', page: auditPage, size: auditPageSize } }),
      ]);
      setRequests(reqRes.data || []);
      setAuditLogs(auditRes.data?.content || []);
      setAuditTotalPages(auditRes.data?.totalPages || 0);
      setAuditTotalElements(auditRes.data?.totalElements || 0);
    } catch (err) {
      notify('error', 'Failed to Load Requests', extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  }, [statusFilter, auditPage, notify]);

  useEffect(() => {
    loadApprovals();
  }, [loadApprovals]);

  const openApprove = (req) => {
    setConfirmState({
      open: true,
      title: 'Approve Bank Account Request',
      message: `Approve ${req.accountType} account request (${req.requestId}) for ${req.customerName} with initial balance ${formatINR(req.initialDeposit)}? A new unique account number will be generated and activated immediately.`,
      confirmLabel: 'Approve & Generate Account #',
      confirmVariant: 'emerald',
      requireReason: false,
      onRun: async () => {
        const res = await api.post(`/account-requests/${req.requestId}/approve`);
        notify(
          'success',
          'Account Activated',
          `Request ${req.requestId} approved. Assigned Account Number: ${res.data.assignedAccountId}`
        );
      },
    });
  };

  const openReject = (req) => {
    setConfirmState({
      open: true,
      title: 'Reject Account Request',
      message: `Reject ${req.accountType} account request (${req.requestId}) from ${req.customerName}? Please specify the rejection reason.`,
      confirmLabel: 'Reject Request',
      confirmVariant: 'rose',
      requireReason: true,
      reasonLabel: 'Rejection Reason',
      reasonPlaceholder: 'e.g. Incomplete verification documents, duplicate application...',
      onRun: async (reason) => {
        await api.post(`/account-requests/${req.requestId}/reject`, { reason });
        notify('warning', 'Request Rejected', `Request ${req.requestId} marked as REJECTED.`);
      },
    });
  };

  const runConfirm = async (reason) => {
    setBusy(true);
    try {
      await confirmState.onRun(reason);
      setConfirmState({ open: false });
      loadApprovals();
      onApprovalChanged?.();
    } catch (err) {
      notify('error', 'Approval Action Failed', extractErrorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  const reqTotalPages = Math.ceil(requests.length / reqPageSize);
  const safeReqPage = reqTotalPages === 0 ? 0 : Math.min(reqPage, reqTotalPages - 1);
  const pagedRequests = requests.slice(safeReqPage * reqPageSize, (safeReqPage + 1) * reqPageSize);

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 18 }}>
      <div className="panel">
        <div className="panel-header">
          <div>
            <h3 className="panel-title">Account Approval Queue</h3>
            <p className="panel-subtitle">
              Only administrators can approve (generates &amp; activates account number) or reject customer applications
            </p>
          </div>
          <div className="toolbar">
            {['PENDING', 'APPROVED', 'REJECTED', 'ALL'].map((st) => (
              <button
                key={st}
                type="button"
                className={`btn btn-sm ${statusFilter === st ? 'btn-primary' : 'btn-secondary'}`}
                onClick={() => {
                  setStatusFilter(st);
                  setReqPage(0);
                }}
              >
                {st}
              </button>
            ))}
            <button type="button" className="btn btn-secondary btn-sm" onClick={loadApprovals} disabled={loading}>
              <RefreshCw size={14} className={loading ? 'spinner' : ''} /> Refresh
            </button>
          </div>
        </div>

        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr>
                <th>Request ID</th>
                <th>Customer</th>
                <th>Account Type</th>
                <th>Initial Deposit</th>
                <th>Purpose</th>
                <th>Request Date</th>
                <th>Status</th>
                <th>Assigned Account / Reason</th>
                <th>Governance Action</th>
              </tr>
            </thead>
            <tbody>
              {pagedRequests.map((r) => (
                <tr key={r.requestId}>
                  <td className="mono" style={{ fontWeight: 700 }}>{r.requestId}</td>
                  <td>
                    <div style={{ fontWeight: 700 }}>{r.customerName}</div>
                    <div style={{ fontSize: '0.76rem', color: 'var(--text-sub)' }}>
                      {r.customerId} &bull; {r.customerEmail}
                    </div>
                  </td>
                  <td><span className={`badge badge-${r.accountType}`}>{r.accountType}</span></td>
                  <td className="tabular" style={{ fontWeight: 700 }}>{formatINR(r.initialDeposit)}</td>
                  <td style={{ color: 'var(--text-sub)', maxWidth: 200 }}>{r.purpose || '—'}</td>
                  <td style={{ color: 'var(--text-sub)' }}>{formatDateTime(r.requestedAt)}</td>
                  <td><span className={`badge badge-${r.status}`}>{r.status}</span></td>
                  <td>
                    {r.status === 'APPROVED' && (
                      <span className="mono" style={{ fontWeight: 700, color: 'var(--emerald)' }}>
                        {r.assignedAccountId}
                      </span>
                    )}
                    {r.status === 'REJECTED' && (
                      <span style={{ color: 'var(--rose)', fontSize: '0.8rem' }}>{r.rejectionReason}</span>
                    )}
                    {r.status === 'PENDING' && (
                      <span style={{ color: 'var(--text-muted)', fontSize: '0.8rem' }}>Awaiting review</span>
                    )}
                  </td>
                  <td>
                    {r.status === 'PENDING' ? (
                      <div className="toolbar">
                        <button type="button" className="btn btn-emerald btn-sm" onClick={() => openApprove(r)}>
                          <CheckCircle2 size={14} /> Approve
                        </button>
                        <button type="button" className="btn btn-rose btn-sm" onClick={() => openReject(r)}>
                          <XCircle size={14} /> Reject
                        </button>
                      </div>
                    ) : (
                      <span style={{ fontSize: '0.78rem', color: 'var(--text-sub)' }}>
                        Reviewed by {r.reviewedBy || 'ADMIN'}
                      </span>
                    )}
                  </td>
                </tr>
              ))}
              {requests.length === 0 && (
                <tr>
                  <td colSpan={9} style={{ textAlign: 'center', padding: 30, color: 'var(--text-muted)' }}>
                    <Clock size={18} style={{ verticalAlign: 'middle', marginRight: 6 }} />
                    No {statusFilter === 'ALL' ? '' : statusFilter.toLowerCase()} account requests found.
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>

        <div className="pagination">
          <span>
            Showing {pagedRequests.length} of {requests.length} requests (Page {reqTotalPages === 0 ? 0 : safeReqPage + 1} of {reqTotalPages})
          </span>
          <div className="toolbar">
            <button type="button" className="btn btn-secondary btn-sm" disabled={safeReqPage <= 0} onClick={() => setReqPage((p) => Math.max(0, p - 1))}>
              <ChevronLeft size={14} /> Prev
            </button>
            <button type="button" className="btn btn-secondary btn-sm" disabled={safeReqPage + 1 >= reqTotalPages} onClick={() => setReqPage((p) => p + 1)}>
              Next <ChevronRight size={14} />
            </button>
          </div>
        </div>
      </div>

      <div className="panel">
        <div className="panel-header">
          <div>
            <h3 className="panel-title">Approval &amp; Rejection Audit Log</h3>
            <p className="panel-subtitle">Immutable record of all administrator account approval decisions</p>
          </div>
          <ShieldCheck size={18} color="var(--emerald)" />
        </div>
        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr>
                <th>Timestamp</th>
                <th>Request ID</th>
                <th>Action</th>
                <th>Actor</th>
                <th>Details / Reason</th>
              </tr>
            </thead>
            <tbody>
              {auditLogs.map((log) => (
                <tr key={log.logId}>
                  <td style={{ color: 'var(--text-sub)' }}>{formatDateTime(log.createdAt)}</td>
                  <td className="mono" style={{ fontWeight: 700 }}>{log.entityId}</td>
                  <td><span className={`badge badge-${log.action}`}>{log.action}</span></td>
                  <td>{log.actorEmail}</td>
                  <td style={{ color: 'var(--text-sub)' }}>
                    {log.details}
                    {log.reason && <span style={{ color: 'var(--rose)' }}> (Reason: {log.reason})</span>}
                  </td>
                </tr>
              ))}
              {auditLogs.length === 0 && (
                <tr>
                  <td colSpan={5} style={{ textAlign: 'center', color: 'var(--text-muted)', padding: 20 }}>
                    No approval audit events recorded yet.
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>

        <div className="pagination">
          <span>
            Page {auditTotalPages === 0 ? 0 : auditPage + 1} of {auditTotalPages} ({auditTotalElements} logs)
          </span>
          <div className="toolbar">
            <button type="button" className="btn btn-secondary btn-sm" disabled={auditPage <= 0} onClick={() => setAuditPage((p) => p - 1)}>
              <ChevronLeft size={14} /> Prev
            </button>
            <button type="button" className="btn btn-secondary btn-sm" disabled={auditPage + 1 >= auditTotalPages} onClick={() => setAuditPage((p) => p + 1)}>
              Next <ChevronRight size={14} />
            </button>
          </div>
        </div>
      </div>

      <ConfirmDialog
        open={confirmState.open}
        title={confirmState.title}
        message={confirmState.message}
        confirmLabel={confirmState.confirmLabel}
        confirmVariant={confirmState.confirmVariant}
        requireReason={confirmState.requireReason}
        reasonLabel={confirmState.reasonLabel}
        reasonPlaceholder={confirmState.reasonPlaceholder}
        loading={busy}
        onConfirm={runConfirm}
        onCancel={() => setConfirmState({ open: false })}
      />
    </div>
  );
}
