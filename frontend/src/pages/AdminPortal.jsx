import { useState, useEffect, useCallback } from 'react';
import {
  LayoutGrid, Users, ClipboardCheck, Wallet, ArrowLeftRight, Gauge,
  FileSpreadsheet, ShieldCheck, RefreshCw, Sun, Moon, Menu, Landmark,
  PlusCircle, Snowflake, PlayCircle, X, ChevronLeft, ChevronRight
} from 'lucide-react';
import api, { extractErrorMessage, formatINR, formatDateTime } from '../api/client';
import Sidebar from '../components/Sidebar';
import ConfirmDialog from '../components/ConfirmDialog';
import { DonutBreakdown, SimpleBarChart } from '../components/Charts';
import CustomerManagementView from './admin/CustomerManagementView';
import AccountApprovalView from './admin/AccountApprovalView';
import PerformanceTestView from './admin/PerformanceTestView';
import SqlReportsView from './admin/SqlReportsView';

export default function AdminPortal({ session, theme, onToggleTheme, onLogout, notify }) {
  const [tab, setTab] = useState('overview');
  const [mobileOpen, setMobileOpen] = useState(false);
  const [loading, setLoading] = useState(false);

  const [summary, setSummary] = useState(null);
  const [accounts, setAccounts] = useState([]);
  const [transactions, setTransactions] = useState([]);
  const [auditLogs, setAuditLogs] = useState([]);

  // Account governance filters & pagination
  const [accSearch, setAccSearch] = useState('');
  const [accPage, setAccPage] = useState(0);
  const accPageSize = 10;
  const [showOpenAccModal, setShowOpenAccModal] = useState(false);
  const [newAccId, setNewAccId] = useState('');
  const [newCustId, setNewCustId] = useState('');
  const [newCustName, setNewCustName] = useState('');
  const [newAccType, setNewAccType] = useState('SAVINGS');
  const [newAccBal, setNewAccBal] = useState('10000');
  const [creatingAcc, setCreatingAcc] = useState(false);

  // Tx ledger pagination & toggle
  const [includeTestTx, setIncludeTestTx] = useState(false);
  const [txPage, setTxPage] = useState(0);
  const [txTotalPages, setTxTotalPages] = useState(0);
  const [txTotalElements, setTxTotalElements] = useState(0);
  const txPageSize = 15;

  // Audit log pagination
  const [auditPage, setAuditPage] = useState(0);
  const [auditTotalPages, setAuditTotalPages] = useState(0);
  const [auditTotalElements, setAuditTotalElements] = useState(0);
  const auditPageSize = 10;

  // Confirm dialog & concurrency simulation output
  const [confirmState, setConfirmState] = useState({ open: false });
  const [confirmBusy, setConfirmBusy] = useState(false);
  const [simResult, setSimResult] = useState(null);
  const [simBusy, setSimBusy] = useState(false);

  const loadAdminOverview = useCallback(async () => {
    setLoading(true);
    try {
      const [sumRes, accRes, txRes, logRes] = await Promise.all([
        api.get('/admin/summary'),
        api.get('/accounts'),
        api.get('/transactions/paged', { params: { page: txPage, size: txPageSize, includeTest: includeTestTx } }),
        api.get('/admin/activity-logs', { params: { page: auditPage, size: auditPageSize } }),
      ]);
      setSummary(sumRes.data);
      setAccounts(accRes.data || []);
      setTransactions(txRes.data?.content || []);
      setTxTotalPages(txRes.data?.totalPages || 0);
      setTxTotalElements(txRes.data?.totalElements || 0);
      setAuditLogs(logRes.data?.content || []);
      setAuditTotalPages(logRes.data?.totalPages || 0);
      setAuditTotalElements(logRes.data?.totalElements || 0);
    } catch (err) {
      notify('error', 'Dashboard Sync Failed', extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  }, [includeTestTx, txPage, auditPage, notify]);

  useEffect(() => {
    loadAdminOverview();
  }, [loadAdminOverview]);

  const handleOpenAccount = async (e) => {
    e.preventDefault();
    setCreatingAcc(true);
    try {
      await api.post('/accounts', {
        accountId: newAccId.trim().toUpperCase(),
        customerId: newCustId.trim().toUpperCase(),
        customerName: newCustName.trim(),
        accountType: newAccType,
        balance: Number(newAccBal || 0),
      });
      notify('success', 'Account Opened', `Account ${newAccId.toUpperCase()} activated successfully.`);
      setShowOpenAccModal(false);
      setNewAccId('');
      setNewCustId('');
      setNewCustName('');
      loadAdminOverview();
    } catch (err) {
      notify('error', 'Failed to Open Account', extractErrorMessage(err));
    } finally {
      setCreatingAcc(false);
    }
  };

  const confirmToggleAccountStatus = (acc) => {
    const next = acc.status === 'ACTIVE' ? 'FROZEN' : 'ACTIVE';
    setConfirmState({
      open: true,
      title: next === 'FROZEN' ? 'Freeze Bank Account' : 'Activate Bank Account',
      message: `Change ${acc.accountId} (${acc.customerName}) status from ${acc.status} to ${next}?`,
      confirmLabel: next === 'FROZEN' ? 'Freeze Account' : 'Activate Account',
      confirmVariant: next === 'FROZEN' ? 'rose' : 'emerald',
      onRun: async () => {
        await api.patch(`/accounts/${acc.accountId}/status`, { status: next });
        notify('info', 'Account Updated', `${acc.accountId} is now ${next}.`);
      },
    });
  };

  const executeConfirm = async () => {
    setConfirmBusy(true);
    try {
      await confirmState.onRun();
      setConfirmState({ open: false });
      loadAdminOverview();
    } catch (err) {
      notify('error', 'Operation Failed', extractErrorMessage(err));
    } finally {
      setConfirmBusy(false);
    }
  };

  const runWithdrawalRaceAudit = async () => {
    setSimBusy(true);
    try {
      const res = await api.post('/admin/simulate/withdrawals', null, {
        params: { accountId: 'ACC1001', amount: 100, threads: 10, totalRequests: 20 },
      });
      setSimResult(res.data);
      notify('success', 'Concurrency Audit Passed', res.data.summary);
      loadAdminOverview();
    } catch (err) {
      notify('error', 'Audit Failed', extractErrorMessage(err));
    } finally {
      setSimBusy(false);
    }
  };

  const runDeadlockStressAudit = async () => {
    setSimBusy(true);
    try {
      const res = await api.post('/admin/simulate/bidirectional-transfers', null, {
        params: { accountA: 'ACC1001', accountB: 'ACC1002', amount: 25, threads: 10, pairs: 15 },
      });
      setSimResult(res.data);
      notify('success', 'Deadlock Stress Test Passed', res.data.summary);
      loadAdminOverview();
    } catch (err) {
      notify('error', 'Audit Failed', extractErrorMessage(err));
    } finally {
      setSimBusy(false);
    }
  };

  const filteredAccounts = accounts.filter((a) => {
    const q = accSearch.trim().toLowerCase();
    return (
      !q ||
      a.accountId.toLowerCase().includes(q) ||
      (a.customerId || '').toLowerCase().includes(q) ||
      (a.customerName || '').toLowerCase().includes(q) ||
      (a.status || '').toLowerCase().includes(q)
    );
  });
  const accTotalPages = Math.ceil(filteredAccounts.length / accPageSize);
  const safeAccPage = accTotalPages === 0 ? 0 : Math.min(accPage, accTotalPages - 1);
  const pagedAccounts = filteredAccounts.slice(safeAccPage * accPageSize, (safeAccPage + 1) * accPageSize);

  const navSections = [
    {
      title: 'Governance Overview',
      items: [
        { id: 'overview', label: 'Executive Dashboard', icon: LayoutGrid },
        { id: 'customers', label: 'Customer Management', icon: Users, badge: summary?.pendingCustomers || 0 },
        { id: 'approvals', label: 'Account Approvals', icon: ClipboardCheck, badge: summary?.pendingAccountRequests || 0 },
      ],
    },
    {
      title: 'Banking Operations',
      items: [
        { id: 'accounts', label: 'All Accounts', icon: Wallet },
        { id: 'transactions', label: 'Transactions Ledger', icon: ArrowLeftRight },
      ],
    },
    {
      title: 'Engineering & BI',
      items: [
        { id: 'performance', label: '50k Performance Test', icon: Gauge },
        { id: 'reports', label: 'SQL Reports', icon: FileSpreadsheet },
        { id: 'audit', label: 'Audit & Concurrency', icon: ShieldCheck },
      ],
    },
  ];

  const tabTitles = {
    overview: 'Admin Executive Dashboard',
    customers: 'Customer Management & Counts',
    approvals: 'Account Approval Workflow',
    accounts: 'Customer Accounts Governance',
    transactions: 'System-Wide Transactions Ledger',
    performance: 'Performance Testing — 50,000 Transactions',
    reports: 'Enterprise SQL Reports',
    audit: 'Audit Logs & Concurrency Verification',
  };

  return (
    <div className="app-shell">
      <Sidebar
        user={session.user}
        navSections={navSections}
        activeTab={tab}
        onSelectTab={setTab}
        onLogout={onLogout}
        openMobile={mobileOpen}
        onCloseMobile={() => setMobileOpen(false)}
      />

      <div className="main-workspace">
        <header className="topbar">
          <div className="topbar-title-group">
            <button type="button" className="mobile-menu-btn" onClick={() => setMobileOpen(true)} aria-label="Open menu">
              <Menu size={18} />
            </button>
            <div>
              <h1 style={{ margin: 0, fontSize: '1.15rem', fontWeight: 800 }}>{tabTitles[tab]}</h1>
              <div style={{ fontSize: '0.78rem', color: 'var(--text-sub)' }}>
                Role: <strong>ADMINISTRATOR</strong> &bull; Real-Time MySQL 8.0 Ledger
              </div>
            </div>
          </div>

          <div className="toolbar">
            <button type="button" className="btn btn-secondary btn-sm" onClick={onToggleTheme}>
              {theme === 'dark' ? <><Sun size={15} /> Light</> : <><Moon size={15} /> Dark</>}
            </button>
            <button type="button" className="btn btn-secondary btn-sm" onClick={loadAdminOverview} disabled={loading}>
              <RefreshCw size={14} className={loading ? 'spinner' : ''} /> Refresh
            </button>
            <button type="button" className="btn btn-primary btn-sm" onClick={() => setTab('performance')}>
              <Gauge size={15} /> 50k Benchmark
            </button>
          </div>
        </header>

        <main className="page-content">
          {tab === 'overview' && (
            <>
              <div className="kpi-grid">
                <div className="kpi-card" style={{ cursor: 'pointer' }} onClick={() => setTab('customers')}>
                  <div className="kpi-top">
                    <span>Total Customers</span>
                    <Users size={17} color="var(--accent-blue)" />
                  </div>
                  <div className="kpi-value tabular">{summary?.totalCustomers ?? 0}</div>
                  <div className="kpi-sub">
                    {summary?.activeCustomers ?? 0} Active &bull; {summary?.pendingCustomers ?? 0} Pending &bull; {summary?.rejectedCustomers ?? 0} Rejected
                  </div>
                </div>

                <div className="kpi-card" style={{ cursor: 'pointer' }} onClick={() => setTab('accounts')}>
                  <div className="kpi-top">
                    <span>Total System Liquidity</span>
                    <Landmark size={17} color="var(--emerald)" />
                  </div>
                  <div className="kpi-value tabular">{formatINR(summary?.totalSystemLiquidity ?? 0)}</div>
                  <div className="kpi-sub">
                    {summary?.activeAccounts ?? 0} Active / {summary?.totalAccounts ?? 0} Total Accounts
                  </div>
                </div>

                <div className="kpi-card" style={{ cursor: 'pointer' }} onClick={() => setTab('approvals')}>
                  <div className="kpi-top">
                    <span>Pending Account Approvals</span>
                    <ClipboardCheck size={17} color="var(--amber)" />
                  </div>
                  <div className="kpi-value tabular" style={{ color: 'var(--amber)' }}>
                    {summary?.pendingAccountRequests ?? 0}
                  </div>
                  <div className="kpi-sub">Click to review pending requests</div>
                </div>

                <div className="kpi-card" style={{ cursor: 'pointer' }} onClick={() => setTab('reports')}>
                  <div className="kpi-top">
                    <span>Total DB Transactions</span>
                    <ArrowLeftRight size={17} color="var(--accent-indigo)" />
                  </div>
                  <div className="kpi-value tabular">
                    {Number(summary?.totalTransactions ?? 0).toLocaleString('en-IN')}
                  </div>
                  <div className="kpi-sub">
                    Avg Execution: {summary?.averageExecutionMs ?? 0} ms
                  </div>
                </div>
              </div>

              <div className="grid-2">
                <div className="panel">
                  <div className="panel-header">
                    <div>
                      <h3 className="panel-title">Customer Status Distribution</h3>
                      <p className="panel-subtitle">Live MySQL aggregation across registered customers</p>
                    </div>
                    <button type="button" className="btn btn-secondary btn-sm" onClick={() => setTab('customers')}>
                      Manage Customers
                    </button>
                  </div>
                  <DonutBreakdown
                    centerLabel="Customers"
                    centerValue={String(summary?.totalCustomers ?? 0)}
                    segments={[
                      { label: 'Active Customers', value: summary?.activeCustomers ?? 0, color: '#10b981' },
                      { label: 'Pending Customers', value: summary?.pendingCustomers ?? 0, color: '#f59e0b' },
                      { label: 'Rejected Customers', value: summary?.rejectedCustomers ?? 0, color: '#f43f5e' },
                    ]}
                  />
                </div>

                <div className="panel">
                  <div className="panel-header">
                    <div>
                      <h3 className="panel-title">Transaction Outcome Distribution</h3>
                      <p className="panel-subtitle">Settled vs Failed/Rejected ledger entries</p>
                    </div>
                    <button type="button" className="btn btn-secondary btn-sm" onClick={() => setTab('reports')}>
                      Open SQL Reports
                    </button>
                  </div>
                  <SimpleBarChart
                    data={[
                      { label: 'Successful Transactions', value: summary?.successfulTransactions ?? 0 },
                      { label: 'Failed / Rejected Transactions', value: summary?.failedOrRejectedTransactions ?? 0 },
                      { label: 'Active Accounts', value: summary?.activeAccounts ?? 0 },
                      { label: 'Frozen Accounts', value: summary?.frozenAccounts ?? 0 },
                    ]}
                    valueFormatter={(v) => Number(v).toLocaleString('en-IN')}
                  />
                </div>
              </div>

              <div className="panel">
                <div className="panel-header">
                  <div>
                    <h3 className="panel-title">Recent Governance &amp; Security Audit Trail</h3>
                    <p className="panel-subtitle">Real-time database log of registrations, approvals, rejections, and benchmarks</p>
                  </div>
                  <button type="button" className="btn btn-secondary btn-sm" onClick={() => setTab('audit')}>
                    View All Logs
                  </button>
                </div>
                <div className="table-wrap">
                  <table className="table">
                    <thead>
                      <tr>
                        <th>Time</th>
                        <th>Entity</th>
                        <th>Action</th>
                        <th>Actor</th>
                        <th>Details</th>
                      </tr>
                    </thead>
                    <tbody>
                      {auditLogs.slice(0, 7).map((l) => (
                        <tr key={l.logId}>
                          <td style={{ color: 'var(--text-sub)' }}>{formatDateTime(l.createdAt)}</td>
                          <td>
                            <span className="badge badge-info">{l.entityType}</span>{' '}
                            <span className="mono" style={{ fontSize: '0.8rem' }}>{l.entityId}</span>
                          </td>
                          <td><span className={`badge badge-${l.action}`}>{l.action}</span></td>
                          <td>{l.actorEmail}</td>
                          <td style={{ color: 'var(--text-sub)' }}>{l.details}</td>
                        </tr>
                      ))}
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
            </>
          )}

          {tab === 'customers' && (
            <CustomerManagementView notify={notify} onStatsChanged={loadAdminOverview} />
          )}

          {tab === 'approvals' && (
            <AccountApprovalView notify={notify} onApprovalChanged={loadAdminOverview} />
          )}

          {tab === 'accounts' && (
            <div className="panel">
              <div className="panel-header">
                <div>
                  <h3 className="panel-title">All Customer Bank Accounts ({filteredAccounts.length})</h3>
                  <p className="panel-subtitle">Admin visibility across all customer accounts (isolated benchmark accounts excluded)</p>
                </div>
                <div className="toolbar">
                  <input
                    className="input"
                    style={{ width: 240 }}
                    placeholder="Search account ID, customer..."
                    value={accSearch}
                    onChange={(e) => {
                      setAccSearch(e.target.value);
                      setAccPage(0);
                    }}
                  />
                  <button type="button" className="btn btn-primary" onClick={() => setShowOpenAccModal(true)}>
                    <PlusCircle size={15} /> Open Account Directly
                  </button>
                </div>
              </div>

              <div className="table-wrap">
                <table className="table">
                  <thead>
                    <tr>
                      <th>Account #</th>
                      <th>Customer</th>
                      <th>Type</th>
                      <th>Balance</th>
                      <th>Status</th>
                      <th>Opened Date</th>
                      <th>Governance</th>
                    </tr>
                  </thead>
                  <tbody>
                    {pagedAccounts.map((acc) => (
                      <tr key={acc.accountId}>
                        <td className="mono" style={{ fontWeight: 800 }}>{acc.accountId}</td>
                        <td>
                          <div style={{ fontWeight: 700 }}>{acc.customerName}</div>
                          <div style={{ fontSize: '0.76rem', color: 'var(--text-sub)' }}>{acc.customerId} &bull; {acc.customerEmail}</div>
                        </td>
                        <td><span className={`badge badge-${acc.accountType}`}>{acc.accountType}</span></td>
                        <td className="tabular" style={{ fontWeight: 800 }}>{formatINR(acc.balance)}</td>
                        <td><span className={`badge badge-${acc.status}`}>{acc.status}</span></td>
                        <td style={{ color: 'var(--text-sub)' }}>{formatDateTime(acc.createdAt)}</td>
                        <td>
                          <button
                            type="button"
                            className={`btn btn-sm ${acc.status === 'ACTIVE' ? 'btn-rose' : 'btn-emerald'}`}
                            onClick={() => confirmToggleAccountStatus(acc)}
                          >
                            {acc.status === 'ACTIVE' ? (
                              <><Snowflake size={14} /> Freeze</>
                            ) : (
                              <><PlayCircle size={14} /> Activate</>
                            )}
                          </button>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>

              <div className="pagination">
                <span>
                  Showing {pagedAccounts.length} of {filteredAccounts.length} accounts (Page {accTotalPages === 0 ? 0 : safeAccPage + 1} of {accTotalPages})
                </span>
                <div className="toolbar">
                  <button type="button" className="btn btn-secondary btn-sm" disabled={safeAccPage <= 0} onClick={() => setAccPage((p) => Math.max(0, p - 1))}>
                    <ChevronLeft size={14} /> Prev
                  </button>
                  <button type="button" className="btn btn-secondary btn-sm" disabled={safeAccPage + 1 >= accTotalPages} onClick={() => setAccPage((p) => p + 1)}>
                    Next <ChevronRight size={14} />
                  </button>
                </div>
              </div>
            </div>
          )}

          {tab === 'transactions' && (
            <div className="panel">
              <div className="panel-header">
                <div>
                  <h3 className="panel-title">System-Wide Transaction Ledger</h3>
                  <p className="panel-subtitle">Paginated transactions persisted in MySQL ({txTotalElements.toLocaleString('en-IN')} total)</p>
                </div>
                <label style={{ display: 'flex', alignItems: 'center', gap: 8, fontSize: '0.84rem', cursor: 'pointer' }}>
                  <input
                    type="checkbox"
                    checked={includeTestTx}
                    onChange={(e) => {
                      setIncludeTestTx(e.target.checked);
                      setTxPage(0);
                    }}
                  />
                  Include 50k Benchmark Transactions
                </label>
              </div>
              <div className="table-wrap">
                <table className="table">
                  <thead>
                    <tr>
                      <th>Transaction ID</th>
                      <th>Type</th>
                      <th>Source</th>
                      <th>Destination</th>
                      <th>Amount</th>
                      <th>Status</th>
                      <th>Channel</th>
                      <th>Timestamp</th>
                    </tr>
                  </thead>
                  <tbody>
                    {transactions.map((t) => (
                      <tr key={t.transactionId}>
                        <td className="mono">{t.transactionId}</td>
                        <td><span className={`badge badge-${t.type}`}>{t.type}</span></td>
                        <td className="mono">{t.sourceAccountId || '—'}</td>
                        <td className="mono">{t.destinationAccountId || '—'}</td>
                        <td className="tabular" style={{ fontWeight: 700 }}>{formatINR(t.amount)}</td>
                        <td><span className={`badge badge-${t.status}`}>{t.status}</span></td>
                        <td>{t.channel}</td>
                        <td style={{ color: 'var(--text-sub)' }}>{formatDateTime(t.createdAt)}</td>
                      </tr>
                    ))}
                    {transactions.length === 0 && (
                      <tr>
                        <td colSpan={8} style={{ textAlign: 'center', color: 'var(--text-muted)', padding: 24 }}>
                          No transactions found.
                        </td>
                      </tr>
                    )}
                  </tbody>
                </table>
              </div>

              <div className="pagination">
                <span>
                  Page {txTotalPages === 0 ? 0 : txPage + 1} of {txTotalPages} ({txTotalElements.toLocaleString('en-IN')} total transactions)
                </span>
                <div className="toolbar">
                  <button type="button" className="btn btn-secondary btn-sm" disabled={txPage <= 0} onClick={() => setTxPage((p) => p - 1)}>
                    <ChevronLeft size={14} /> Prev
                  </button>
                  <button type="button" className="btn btn-secondary btn-sm" disabled={txPage + 1 >= txTotalPages} onClick={() => setTxPage((p) => p + 1)}>
                    Next <ChevronRight size={14} />
                  </button>
                </div>
              </div>
            </div>
          )}

          {tab === 'performance' && (
            <PerformanceTestView notify={notify} onCompleted={loadAdminOverview} />
          )}

          {tab === 'reports' && <SqlReportsView notify={notify} />}

          {tab === 'audit' && (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 18 }}>
              <div className="panel">
                <div className="panel-header">
                  <div>
                    <h3 className="panel-title">ACID Concurrency &amp; Deadlock Verification Suite</h3>
                    <p className="panel-subtitle">Live multi-threaded stress checks on pessimistic row locks</p>
                  </div>
                </div>
                <div className="grid-2">
                  <div style={{ padding: 16, borderRadius: 12, border: '1px solid var(--border)', background: 'var(--bg-subcard)' }}>
                    <h4 style={{ margin: '0 0 6px' }}>Double-Spend Protection Test</h4>
                    <p style={{ margin: '0 0 12px', fontSize: '0.82rem', color: 'var(--text-sub)' }}>
                      Fires 20 concurrent ₹100 withdrawal requests across 10 threads on ACC1001.
                    </p>
                    <button type="button" className="btn btn-amber btn-sm" onClick={runWithdrawalRaceAudit} disabled={simBusy}>
                      Run Double-Spend Audit
                    </button>
                  </div>
                  <div style={{ padding: 16, borderRadius: 12, border: '1px solid var(--border)', background: 'var(--bg-subcard)' }}>
                    <h4 style={{ margin: '0 0 6px' }}>Bidirectional Deadlock Stress Test</h4>
                    <p style={{ margin: '0 0 12px', fontSize: '0.82rem', color: 'var(--text-sub)' }}>
                      Executes simultaneous cross-transfers (ACC1001 ↔ ACC1002) using ordered locks.
                    </p>
                    <button type="button" className="btn btn-primary btn-sm" onClick={runDeadlockStressAudit} disabled={simBusy}>
                      Run Deadlock Stress Test
                    </button>
                  </div>
                </div>
                {simResult && (
                  <div className="alert alert-success" style={{ marginTop: 14 }}>
                    <ShieldCheck size={18} style={{ flexShrink: 0 }} />
                    <div>
                      <strong>{simResult.scenario}:</strong> {simResult.summary} | TPS: {simResult.throughputTps} | Duration: {simResult.durationMs}ms | Consistent: {String(simResult.consistent)}
                    </div>
                  </div>
                )}
              </div>

              <div className="panel">
                <div className="panel-header">
                  <div>
                    <h3 className="panel-title">Complete Admin Governance Audit Log</h3>
                    <p className="panel-subtitle">Database-persisted audit history</p>
                  </div>
                </div>
                <div className="table-wrap">
                  <table className="table">
                    <thead>
                      <tr>
                        <th>Timestamp</th>
                        <th>Entity</th>
                        <th>Entity ID</th>
                        <th>Action</th>
                        <th>Actor</th>
                        <th>Details</th>
                      </tr>
                    </thead>
                    <tbody>
                      {auditLogs.map((l) => (
                        <tr key={l.logId}>
                          <td style={{ color: 'var(--text-sub)' }}>{formatDateTime(l.createdAt)}</td>
                          <td><span className="badge badge-info">{l.entityType}</span></td>
                          <td className="mono">{l.entityId}</td>
                          <td><span className={`badge badge-${l.action}`}>{l.action}</span></td>
                          <td>{l.actorEmail}</td>
                          <td style={{ color: 'var(--text-sub)' }}>
                            {l.details} {l.reason ? `(Reason: ${l.reason})` : ''}
                          </td>
                        </tr>
                      ))}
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
            </div>
          )}
        </main>
      </div>

      {/* OPEN ACCOUNT DIRECTLY MODAL */}
      {showOpenAccModal && (
        <div className="modal-backdrop" onClick={() => !creatingAcc && setShowOpenAccModal(false)}>
          <div className="modal-card" onClick={(e) => e.stopPropagation()}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 14 }}>
              <h3 style={{ margin: 0 }}>Open New Bank Account (Admin)</h3>
              <button type="button" className="btn btn-secondary btn-sm" onClick={() => setShowOpenAccModal(false)} disabled={creatingAcc}>
                <X size={15} />
              </button>
            </div>
            <form onSubmit={handleOpenAccount}>
              <div className="form-group">
                <label className="field-label">Account Number (ID)</label>
                <input className="input mono" placeholder="e.g. ACC5001" value={newAccId} onChange={(e) => setNewAccId(e.target.value)} required />
              </div>
              <div className="form-group">
                <label className="field-label">Customer ID</label>
                <input className="input mono" placeholder="e.g. CUST001" value={newCustId} onChange={(e) => setNewCustId(e.target.value)} required />
              </div>
              <div className="form-group">
                <label className="field-label">Customer Full Name (if new)</label>
                <input className="input" placeholder="Full legal name" value={newCustName} onChange={(e) => setNewCustName(e.target.value)} required />
              </div>
              <div className="form-group">
                <label className="field-label">Account Type</label>
                <select className="select" value={newAccType} onChange={(e) => setNewAccType(e.target.value)}>
                  <option value="SAVINGS">SAVINGS</option>
                  <option value="CURRENT">CURRENT</option>
                  <option value="CORPORATE">CORPORATE</option>
                </select>
              </div>
              <div className="form-group">
                <label className="field-label">Initial Deposit (₹ INR)</label>
                <input type="number" min="0" step="0.01" className="input tabular" value={newAccBal} onChange={(e) => setNewAccBal(e.target.value)} required />
              </div>
              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 10 }}>
                <button type="button" className="btn btn-secondary" onClick={() => setShowOpenAccModal(false)} disabled={creatingAcc}>Cancel</button>
                <button type="submit" className="btn btn-primary" disabled={creatingAcc}>
                  {creatingAcc && <span className="spinner" />} Create Account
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
        loading={confirmBusy}
        onConfirm={executeConfirm}
        onCancel={() => setConfirmState({ open: false })}
      />
    </div>
  );
}
