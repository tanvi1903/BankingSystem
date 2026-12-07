import { useState, useEffect, useCallback } from 'react';
import {
  Users, UserCheck, Clock, UserX, Search, PlusCircle, CheckCircle2,
  XCircle, Eye, ShieldAlert, ChevronLeft, ChevronRight, X
} from 'lucide-react';
import api, { extractErrorMessage, formatINR, formatDateTime } from '../../api/client';
import ConfirmDialog from '../../components/ConfirmDialog';

export default function CustomerManagementView({ notify, onStatsChanged }) {
  const [stats, setStats] = useState({
    totalCustomers: 0,
    activeCustomers: 0,
    pendingCustomers: 0,
    rejectedCustomers: 0,
  });
  const [customers, setCustomers] = useState([]);
  const [page, setPage] = useState(0);
  const [size] = useState(8);
  const [totalPages, setTotalPages] = useState(0);
  const [totalElements, setTotalElements] = useState(0);
  const [statusFilter, setStatusFilter] = useState('ALL');
  const [search, setSearch] = useState('');
  const [sortBy, setSortBy] = useState('createdAt');
  const [sortDir, setSortDir] = useState('desc');
  const [loading, setLoading] = useState(false);

  // Inspect modal
  const [inspected, setInspected] = useState(null);
  const [inspectLoading, setInspectLoading] = useState(false);
  const [inspectAccPage, setInspectAccPage] = useState(0);
  const inspectAccPageSize = 5;

  // Create customer modal
  const [showCreate, setShowCreate] = useState(false);
  const [newName, setNewName] = useState('');
  const [newEmail, setNewEmail] = useState('');
  const [newPhone, setNewPhone] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [newStatus, setNewStatus] = useState('ACTIVE');
  const [creating, setCreating] = useState(false);

  // Confirm dialog
  const [confirmState, setConfirmState] = useState({ open: false });
  const [actionBusy, setActionBusy] = useState(false);

  const loadCustomers = useCallback(async () => {
    setLoading(true);
    try {
      const [statsRes, listRes] = await Promise.all([
        api.get('/admin/customers/stats'),
        api.get('/admin/customers', {
          params: {
            status: statusFilter,
            search: search.trim() || undefined,
            page,
            size,
            sortBy,
            sortDir,
          },
        }),
      ]);
      setStats(statsRes.data);
      setCustomers(listRes.data.content || []);
      setTotalPages(listRes.data.totalPages || 0);
      setTotalElements(listRes.data.totalElements || 0);
    } catch (err) {
      notify('error', 'Failed to Load Customers', extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  }, [statusFilter, search, page, size, sortBy, sortDir, notify]);

  useEffect(() => {
    loadCustomers();
  }, [loadCustomers]);

  const toggleSort = (col) => {
    if (sortBy === col) {
      setSortDir((d) => (d === 'asc' ? 'desc' : 'asc'));
    } else {
      setSortBy(col);
      setSortDir('asc');
    }
    setPage(0);
  };

  const inspectCustomer = async (customerId) => {
    setInspectLoading(true);
    setInspectAccPage(0);
    try {
      const res = await api.get(`/admin/customers/${customerId}`);
      setInspected(res.data);
    } catch (err) {
      notify('error', 'Load Failed', extractErrorMessage(err));
    } finally {
      setInspectLoading(false);
    }
  };

  const handleCreateCustomer = async (e) => {
    e.preventDefault();
    setCreating(true);
    try {
      await api.post('/admin/customers', {
        fullName: newName.trim(),
        email: newEmail.trim(),
        phone: newPhone.trim(),
        password: newPassword || 'Pass@123',
        status: newStatus,
      });
      notify('success', 'Customer Created', `${newName} has been added to the customer directory.`);
      setShowCreate(false);
      setNewName('');
      setNewEmail('');
      setNewPhone('');
      setNewPassword('');
      loadCustomers();
      onStatsChanged?.();
    } catch (err) {
      notify('error', 'Create Failed', extractErrorMessage(err));
    } finally {
      setCreating(false);
    }
  };

  const openApproveConfirm = (c) => {
    setConfirmState({
      open: true,
      title: 'Approve Customer Profile',
      message: `Approve ${c.fullName} (${c.email}) and mark KYC as VERIFIED?`,
      confirmLabel: 'Approve Customer',
      confirmVariant: 'emerald',
      requireReason: false,
      onRun: async () => {
        await api.patch(`/admin/customers/${c.customerId}/approve`);
        notify('success', 'Customer Approved', `${c.fullName} is now ACTIVE.`);
      },
    });
  };

  const openRejectConfirm = (c) => {
    setConfirmState({
      open: true,
      title: 'Reject Customer Application',
      message: `Reject ${c.fullName} (${c.email})? They will be prevented from logging in or transacting.`,
      confirmLabel: 'Reject Customer',
      confirmVariant: 'rose',
      requireReason: true,
      reasonLabel: 'Rejection Reason',
      reasonPlaceholder: 'e.g. Invalid KYC documentation...',
      onRun: async (reason) => {
        await api.patch(`/admin/customers/${c.customerId}/reject`, { reason });
        notify('warning', 'Customer Rejected', `${c.fullName} has been marked REJECTED.`);
      },
    });
  };

  const openSuspendToggleConfirm = (c) => {
    const nextStatus = c.status === 'SUSPENDED' ? 'ACTIVE' : 'SUSPENDED';
    setConfirmState({
      open: true,
      title: nextStatus === 'SUSPENDED' ? 'Suspend Customer' : 'Reactivate Customer',
      message: `Change ${c.fullName}'s status from ${c.status} to ${nextStatus}?`,
      confirmLabel: nextStatus === 'SUSPENDED' ? 'Suspend' : 'Reactivate',
      confirmVariant: nextStatus === 'SUSPENDED' ? 'rose' : 'emerald',
      requireReason: false,
      onRun: async () => {
        await api.patch(`/admin/customers/${c.customerId}/status`, { status: nextStatus });
        notify('info', 'Status Updated', `${c.fullName} is now ${nextStatus}.`);
      },
    });
  };

  const executeConfirm = async (reason) => {
    if (!confirmState.onRun) return;
    setActionBusy(true);
    try {
      await confirmState.onRun(reason);
      setConfirmState({ open: false });
      loadCustomers();
      onStatsChanged?.();
    } catch (err) {
      notify('error', 'Action Failed', extractErrorMessage(err));
    } finally {
      setActionBusy(false);
    }
  };

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 18 }}>
      <div className="kpi-grid">
        <div className="kpi-card">
          <div className="kpi-top">
            <span>Total Customers</span>
            <div className="kpi-icon" style={{ background: 'var(--blue-bg)', color: 'var(--accent-blue)' }}>
              <Users size={18} />
            </div>
          </div>
          <div className="kpi-value tabular">{stats.totalCustomers}</div>
          <div className="kpi-sub">Registered non-test customers</div>
        </div>

        <div className="kpi-card">
          <div className="kpi-top">
            <span>Active Customers</span>
            <div className="kpi-icon" style={{ background: 'var(--emerald-bg)', color: 'var(--emerald)' }}>
              <UserCheck size={18} />
            </div>
          </div>
          <div className="kpi-value tabular" style={{ color: 'var(--emerald)' }}>{stats.activeCustomers}</div>
          <div className="kpi-sub">Verified &amp; active profiles</div>
        </div>

        <div className="kpi-card">
          <div className="kpi-top">
            <span>Pending Customers</span>
            <div className="kpi-icon" style={{ background: 'var(--amber-bg)', color: 'var(--amber)' }}>
              <Clock size={18} />
            </div>
          </div>
          <div className="kpi-value tabular" style={{ color: 'var(--amber)' }}>{stats.pendingCustomers}</div>
          <div className="kpi-sub">Awaiting KYC approval</div>
        </div>

        <div className="kpi-card">
          <div className="kpi-top">
            <span>Rejected Customers</span>
            <div className="kpi-icon" style={{ background: 'var(--rose-bg)', color: 'var(--rose)' }}>
              <UserX size={18} />
            </div>
          </div>
          <div className="kpi-value tabular" style={{ color: 'var(--rose)' }}>{stats.rejectedCustomers}</div>
          <div className="kpi-sub">Declined registrations</div>
        </div>
      </div>

      <div className="panel">
        <div className="panel-header">
          <div>
            <h3 className="panel-title">Customer Directory &amp; KYC Governance</h3>
            <p className="panel-subtitle">Search, filter, inspect linked accounts, and approve or reject customer profiles</p>
          </div>
          <div className="toolbar">
            <div style={{ position: 'relative' }}>
              <Search size={15} style={{ position: 'absolute', left: 10, top: '50%', transform: 'translateY(-50%)', color: 'var(--text-muted)' }} />
              <input
                className="input"
                style={{ paddingLeft: 32, width: 230 }}
                placeholder="Search ID, name, email, phone..."
                value={search}
                onChange={(e) => {
                  setSearch(e.target.value);
                  setPage(0);
                }}
              />
            </div>
            <select
              className="select"
              style={{ width: 150 }}
              value={statusFilter}
              onChange={(e) => {
                setStatusFilter(e.target.value);
                setPage(0);
              }}
            >
              <option value="ALL">All Statuses</option>
              <option value="ACTIVE">ACTIVE</option>
              <option value="PENDING">PENDING</option>
              <option value="REJECTED">REJECTED</option>
              <option value="SUSPENDED">SUSPENDED</option>
            </select>
            <button type="button" className="btn btn-primary" onClick={() => setShowCreate(true)}>
              <PlusCircle size={15} /> New Customer
            </button>
          </div>
        </div>

        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr>
                <th className="sortable" onClick={() => toggleSort('customerId')}>Customer ID</th>
                <th className="sortable" onClick={() => toggleSort('fullName')}>Full Name</th>
                <th className="sortable" onClick={() => toggleSort('email')}>Contact</th>
                <th>Accounts</th>
                <th>Total Balance</th>
                <th className="sortable" onClick={() => toggleSort('status')}>Status / KYC</th>
                <th className="sortable" onClick={() => toggleSort('createdAt')}>Registered</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {loading && customers.length === 0 ? (
                <tr>
                  <td colSpan={8} style={{ textAlign: 'center', padding: 30, color: 'var(--text-sub)' }}>
                    <span className="spinner" style={{ marginRight: 8 }} /> Loading customers...
                  </td>
                </tr>
              ) : customers.length === 0 ? (
                <tr>
                  <td colSpan={8} style={{ textAlign: 'center', padding: 30, color: 'var(--text-muted)' }}>
                    No customers match the current filter.
                  </td>
                </tr>
              ) : (
                customers.map((c) => (
                  <tr key={c.customerId}>
                    <td className="mono" style={{ fontWeight: 700 }}>{c.customerId}</td>
                    <td style={{ fontWeight: 700 }}>{c.fullName}</td>
                    <td>
                      <div>{c.email}</div>
                      <div style={{ fontSize: '0.76rem', color: 'var(--text-sub)' }}>{c.phone}</div>
                    </td>
                    <td className="tabular">{c.accountCount}</td>
                    <td className="tabular" style={{ fontWeight: 700 }}>{formatINR(c.totalBalance)}</td>
                    <td>
                      <span className={`badge badge-${c.status}`}>{c.status}</span>
                      <div style={{ fontSize: '0.72rem', color: 'var(--text-sub)', marginTop: 3 }}>KYC: {c.kycStatus}</div>
                    </td>
                    <td style={{ color: 'var(--text-sub)' }}>{formatDateTime(c.createdAt)}</td>
                    <td>
                      <div className="toolbar">
                        <button type="button" className="btn btn-secondary btn-sm" onClick={() => inspectCustomer(c.customerId)} title="Inspect customer & accounts">
                          <Eye size={14} /> View
                        </button>
                        {c.status === 'PENDING' && (
                          <>
                            <button type="button" className="btn btn-emerald btn-sm" onClick={() => openApproveConfirm(c)}>
                              <CheckCircle2 size={14} /> Approve
                            </button>
                            <button type="button" className="btn btn-rose btn-sm" onClick={() => openRejectConfirm(c)}>
                              <XCircle size={14} /> Reject
                            </button>
                          </>
                        )}
                        {(c.status === 'ACTIVE' || c.status === 'SUSPENDED') && (
                          <button type="button" className="btn btn-amber btn-sm" onClick={() => openSuspendToggleConfirm(c)}>
                            <ShieldAlert size={14} /> {c.status === 'SUSPENDED' ? 'Activate' : 'Suspend'}
                          </button>
                        )}
                      </div>
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>

        <div className="pagination">
          <span>
            Showing {customers.length} of {totalElements} customers (Page {totalPages === 0 ? 0 : page + 1} of {totalPages})
          </span>
          <div className="toolbar">
            <button type="button" className="btn btn-secondary btn-sm" disabled={page <= 0} onClick={() => setPage((p) => p - 1)}>
              <ChevronLeft size={14} /> Prev
            </button>
            <button type="button" className="btn btn-secondary btn-sm" disabled={page + 1 >= totalPages} onClick={() => setPage((p) => p + 1)}>
              Next <ChevronRight size={14} />
            </button>
          </div>
        </div>
      </div>

      {/* INSPECT CUSTOMER MODAL */}
      {(inspected || inspectLoading) && (
        <div className="modal-backdrop" onClick={() => setInspected(null)}>
          <div className="modal-card modal-lg" onClick={(e) => e.stopPropagation()}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 14 }}>
              <h3 style={{ margin: 0 }}>
                {inspectLoading ? 'Loading Customer Profile...' : `${inspected.fullName} (${inspected.customerId})`}
              </h3>
              <button type="button" className="btn btn-secondary btn-sm" onClick={() => setInspected(null)}>
                <X size={15} />
              </button>
            </div>
            {inspected && (
              <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
                <div className="grid-2">
                  <div style={{ padding: 12, borderRadius: 10, background: 'var(--bg-subcard)', border: '1px solid var(--border)' }}>
                    <div style={{ fontSize: '0.75rem', color: 'var(--text-sub)' }}>Email &amp; Phone</div>
                    <div style={{ fontWeight: 700 }}>{inspected.email}</div>
                    <div style={{ fontSize: '0.84rem', color: 'var(--text-sub)' }}>{inspected.phone}</div>
                  </div>
                  <div style={{ padding: 12, borderRadius: 10, background: 'var(--bg-subcard)', border: '1px solid var(--border)' }}>
                    <div style={{ fontSize: '0.75rem', color: 'var(--text-sub)' }}>Status &amp; KYC</div>
                    <div style={{ display: 'flex', gap: 8, marginTop: 4 }}>
                      <span className={`badge badge-${inspected.status}`}>{inspected.status}</span>
                      <span className={`badge badge-${inspected.kycStatus}`}>{inspected.kycStatus}</span>
                    </div>
                    {inspected.rejectionReason && (
                      <div style={{ fontSize: '0.78rem', color: 'var(--rose)', marginTop: 6 }}>Reason: {inspected.rejectionReason}</div>
                    )}
                  </div>
                </div>

                <div>
                  <h4 style={{ margin: '0 0 8px' }}>Linked Bank Accounts ({inspected.accounts?.length || 0})</h4>
                  <div className="table-wrap">
                    <table className="table">
                      <thead>
                        <tr>
                          <th>Account #</th>
                          <th>Type</th>
                          <th>Balance</th>
                          <th>Status</th>
                          <th>Opened</th>
                        </tr>
                      </thead>
                      <tbody>
                        {(inspected.accounts || [])
                          .slice(inspectAccPage * inspectAccPageSize, (inspectAccPage + 1) * inspectAccPageSize)
                          .map((a) => (
                          <tr key={a.accountId}>
                            <td className="mono" style={{ fontWeight: 700 }}>{a.accountId}</td>
                            <td><span className={`badge badge-${a.accountType}`}>{a.accountType}</span></td>
                            <td className="tabular" style={{ fontWeight: 700 }}>{formatINR(a.balance)}</td>
                            <td><span className={`badge badge-${a.status}`}>{a.status}</span></td>
                            <td style={{ color: 'var(--text-sub)' }}>{formatDateTime(a.createdAt)}</td>
                          </tr>
                        ))}
                        {(!inspected.accounts || inspected.accounts.length === 0) && (
                          <tr>
                            <td colSpan={5} style={{ textAlign: 'center', color: 'var(--text-muted)' }}>No bank accounts linked.</td>
                          </tr>
                        )}
                      </tbody>
                    </table>
                  </div>
                  {(inspected.accounts?.length || 0) > 0 && (
                    <div className="pagination">
                      <span>
                        Page {inspectAccPage + 1} of {Math.ceil(inspected.accounts.length / inspectAccPageSize)} ({inspected.accounts.length} accounts)
                      </span>
                      <div className="toolbar">
                        <button type="button" className="btn btn-secondary btn-sm" disabled={inspectAccPage <= 0} onClick={() => setInspectAccPage((p) => Math.max(0, p - 1))}>
                          <ChevronLeft size={14} /> Prev
                        </button>
                        <button
                          type="button"
                          className="btn btn-secondary btn-sm"
                          disabled={(inspectAccPage + 1) * inspectAccPageSize >= inspected.accounts.length}
                          onClick={() => setInspectAccPage((p) => p + 1)}
                        >
                          Next <ChevronRight size={14} />
                        </button>
                      </div>
                    </div>
                  )}
                </div>
              </div>
            )}
          </div>
        </div>
      )}

      {/* CREATE CUSTOMER MODAL */}
      {showCreate && (
        <div className="modal-backdrop" onClick={() => !creating && setShowCreate(false)}>
          <div className="modal-card" onClick={(e) => e.stopPropagation()}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 14 }}>
              <h3 style={{ margin: 0 }}>Register New Customer (Admin)</h3>
              <button type="button" className="btn btn-secondary btn-sm" onClick={() => setShowCreate(false)} disabled={creating}>
                <X size={15} />
              </button>
            </div>
            <form onSubmit={handleCreateCustomer} autoComplete="off">
              <div className="form-group">
                <label className="field-label">Full Name</label>
                <input className="input" value={newName} onChange={(e) => setNewName(e.target.value)} required />
              </div>
              <div className="form-group">
                <label className="field-label">Email Address</label>
                <input type="email" className="input" value={newEmail} onChange={(e) => setNewEmail(e.target.value)} required />
              </div>
              <div className="form-group">
                <label className="field-label">Phone Number</label>
                <input className="input" value={newPhone} onChange={(e) => setNewPhone(e.target.value)} required />
              </div>
              <div className="form-group">
                <label className="field-label">Initial Password</label>
                <input type="password" className="input" minLength={6} value={newPassword} onChange={(e) => setNewPassword(e.target.value)} placeholder="Min 6 characters" required />
              </div>
              <div className="form-group">
                <label className="field-label">Initial Status</label>
                <select className="select" value={newStatus} onChange={(e) => setNewStatus(e.target.value)}>
                  <option value="ACTIVE">ACTIVE (Pre-Verified)</option>
                  <option value="PENDING">PENDING (Needs Review)</option>
                </select>
              </div>
              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 10 }}>
                <button type="button" className="btn btn-secondary" onClick={() => setShowCreate(false)} disabled={creating}>Cancel</button>
                <button type="submit" className="btn btn-primary" disabled={creating}>
                  {creating && <span className="spinner" />} Create Customer
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      <ConfirmDialog
        open={confirmState.open}
        title={confirmState.title}
        message={confirmState.message}
        confirmLabel={confirmState.confirmLabel}
        confirmVariant={confirmState.confirmVariant}
        requireReason={confirmState.requireReason}
        reasonLabel={confirmState.reasonLabel}
        reasonPlaceholder={confirmState.reasonPlaceholder}
        loading={actionBusy}
        onConfirm={executeConfirm}
        onCancel={() => setConfirmState({ open: false })}
      />
    </div>
  );
}
