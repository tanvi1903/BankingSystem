import { useState, useEffect, useCallback } from 'react';
import {
  LayoutGrid, Wallet, ArrowLeftRight, FilePlus2, UserCheck,
  ArrowDownCircle, ArrowUpCircle, Send, RefreshCw, Download,
  Sun, Moon, Menu, PlusCircle, Clock, CheckCircle2, AlertTriangle, X,
  ChevronLeft, ChevronRight
} from 'lucide-react';
import api, { extractErrorMessage, formatINR, formatDateTime } from '../api/client';
import Sidebar from '../components/Sidebar';
import { SimpleBarChart } from '../components/Charts';

export default function CustomerPortal({ session, theme, onToggleTheme, onLogout, notify }) {
  const [tab, setTab] = useState('overview');
  const [mobileOpen, setMobileOpen] = useState(false);
  const [loading, setLoading] = useState(true);
  const [profile, setProfile] = useState(session.user);
  const [accounts, setAccounts] = useState([]);
  const [requests, setRequests] = useState([]);
  const [transactions, setTransactions] = useState([]);

  // Filters & Pagination
  const [txTypeFilter, setTxTypeFilter] = useState('ALL');
  const [txSearch, setTxSearch] = useState('');
  const [accPage, setAccPage] = useState(0);
  const [appPage, setAppPage] = useState(0);
  const [txPage, setTxPage] = useState(0);
  const accPageSize = 8;
  const appPageSize = 8;
  const txPageSize = 10;

  // Transaction Modal
  const [showTxModal, setShowTxModal] = useState(false);
  const [txType, setTxType] = useState('DEPOSIT');
  const [srcAccount, setSrcAccount] = useState('');
  const [destAccount, setDestAccount] = useState('');
  const [destMode, setDestMode] = useState('OWN'); // 'OWN' | 'EXTERNAL'
  const [txAmount, setTxAmount] = useState('');
  const [txBusy, setTxBusy] = useState(false);

  // Account Request Modal
  const [showReqModal, setShowReqModal] = useState(false);
  const [reqType, setReqType] = useState('SAVINGS');
  const [reqDeposit, setReqDeposit] = useState('5000');
  const [reqPurpose, setReqPurpose] = useState('');
  const [reqBusy, setReqBusy] = useState(false);

  const loadData = useCallback(async (silent = false) => {
    if (!silent) setLoading(true);
    try {
      const [meRes, accRes, reqRes, txRes] = await Promise.all([
        api.get('/auth/me'),
        api.get('/accounts'),
        api.get('/account-requests'),
        api.get('/transactions'),
      ]);
      setProfile(meRes.data);
      setAccounts(accRes.data || []);
      setRequests(reqRes.data || []);
      setTransactions(txRes.data || []);
    } catch (err) {
      if (!silent) {
        notify('error', 'Sync Failed', extractErrorMessage(err, 'Failed to load your banking data.'));
      }
    } finally {
      if (!silent) setLoading(false);
    }
  }, [notify]);

  useEffect(() => {
    loadData(false);
  }, [loadData]);

  // Keep account status fresh when admin freezes/activates accounts in another tab or window
  useEffect(() => {
    const refreshSilently = () => {
      if (document.visibilityState === 'visible') {
        loadData(true);
      }
    };
    window.addEventListener('focus', refreshSilently);
    document.addEventListener('visibilitychange', refreshSilently);
    const timer = setInterval(() => loadData(true), 10000);
    return () => {
      window.removeEventListener('focus', refreshSilently);
      document.removeEventListener('visibilitychange', refreshSilently);
      clearInterval(timer);
    };
  }, [loadData]);

  useEffect(() => {
    loadData(true);
  }, [tab, loadData]);

  const activeAccounts = accounts.filter((a) => a.status === 'ACTIVE');
  const frozenAccounts = accounts.filter((a) => a.status === 'FROZEN');
  const totalBalance = accounts.reduce((sum, a) => sum + Number(a.balance || 0), 0);
  const pendingReqCount = requests.filter((r) => r.status === 'PENDING').length;

  useEffect(() => {
    if (!showTxModal) return;
    const currentActive = accounts.filter((a) => a.status === 'ACTIVE');
    if (currentActive.length === 0) {
      setShowTxModal(false);
      notify('warning', 'Account Unavailable', 'Transactions are disabled because you have no ACTIVE accounts.');
      return;
    }
    const targetAccId = txType === 'DEPOSIT' ? destAccount : srcAccount;
    if (targetAccId && !currentActive.some((a) => a.accountId === targetAccId)) {
      setShowTxModal(false);
      notify('warning', 'Account Frozen or Inactive', `Account ${targetAccId} is no longer ACTIVE. Transactions on it are blocked.`);
    }
  }, [showTxModal, accounts, txType, srcAccount, destAccount, notify]);

  const syncModalFields = (nextType, nextSrc, currentActive) => {
    const validSrc = currentActive.some((a) => a.accountId === nextSrc)
      ? nextSrc
      : (currentActive[0]?.accountId || '');
    setSrcAccount(validSrc);
    if (nextType === 'TRANSFER') {
      const otherOwn = currentActive.find((a) => a.accountId !== validSrc)?.accountId || '';
      setDestMode(otherOwn ? 'OWN' : 'EXTERNAL');
      setDestAccount(otherOwn);
    } else {
      setDestAccount(validSrc);
    }
  };

  const openTxModal = async (type, preselectAccountId = '') => {
    let latestAccounts = accounts;
    try {
      const accRes = await api.get('/accounts');
      latestAccounts = accRes.data || [];
      setAccounts(latestAccounts);
    } catch {
      // Fall back to current state if refresh fails transiently; backend still validates
    }
    const latestActive = latestAccounts.filter((a) => a.status === 'ACTIVE');

    if (preselectAccountId && !latestActive.some((a) => a.accountId === preselectAccountId)) {
      notify('error', 'Account Blocked', `Account ${preselectAccountId} is not ACTIVE and cannot perform transactions.`);
      return;
    }
    if (latestActive.length === 0) {
      notify('error', 'No Active Accounts', 'You have no ACTIVE accounts available for transactions.');
      return;
    }
    setTxType(type);
    setTxAmount('');
    const fallbackAcc = preselectAccountId || latestActive[0]?.accountId || '';
    syncModalFields(type, fallbackAcc, latestActive);
    setShowTxModal(true);
  };

  const switchTxType = (nextType) => {
    setTxType(nextType);
    syncModalFields(nextType, srcAccount, activeAccounts);
  };

  const handleTransactionSubmit = async (e) => {
    e.preventDefault();
    const amt = parseFloat(txAmount);
    if (Number.isNaN(amt) || amt <= 0) {
      notify('error', 'Invalid Amount', 'Please enter an amount greater than ₹0.00.');
      return;
    }

    const ownAccountId = (txType === 'DEPOSIT' ? destAccount : srcAccount).trim();
    if (!activeAccounts.some((a) => a.accountId === ownAccountId)) {
      notify('error', 'Account Not Active', `Account ${ownAccountId || 'selected'} is not ACTIVE. Transactions are blocked.`);
      setShowTxModal(false);
      loadData(true);
      return;
    }

    setTxBusy(true);
    const txId = `TX-${Date.now()}-${Math.floor(Math.random() * 900 + 100)}`;
    const payload = {
      transactionId: txId,
      type: txType,
      amount: amt,
      channel: 'WEB',
      ...(txType !== 'DEPOSIT' ? { sourceAccountId: srcAccount.trim() } : {}),
      ...(txType !== 'WITHDRAWAL' ? { destinationAccountId: destAccount.trim() } : {}),
    };

    try {
      await api.post('/transactions/process', payload);
      notify('success', `${txType} Completed`, `${formatINR(amt)} processed cleanly (${txId}).`);
      setShowTxModal(false);
      loadData(true);
    } catch (err) {
      const msg = extractErrorMessage(err, 'Transaction was declined by server validation.');
      notify('error', `${txType} Failed`, msg);
      if (/not active|frozen|suspended|rejected|403/i.test(msg)) {
        setShowTxModal(false);
      }
      loadData(true);
    } finally {
      setTxBusy(false);
    }
  };

  const handleAccountRequestSubmit = async (e) => {
    e.preventDefault();
    const dep = parseFloat(reqDeposit || '0');
    if (Number.isNaN(dep) || dep < 0) {
      notify('error', 'Invalid Deposit', 'Initial deposit must be zero or greater.');
      return;
    }
    setReqBusy(true);
    try {
      const res = await api.post('/account-requests', {
        accountType: reqType,
        initialDeposit: dep,
        purpose: reqPurpose.trim() || 'Personal Banking',
      });
      notify('success', 'Application Submitted', `Request ${res.data.requestId} is now PENDING administrator approval.`);
      setShowReqModal(false);
      setReqPurpose('');
      loadData();
      setTab('applications');
    } catch (err) {
      notify('error', 'Request Failed', extractErrorMessage(err));
    } finally {
      setReqBusy(false);
    }
  };

  const exportTransactionsCsv = () => {
    const headers = ['Transaction ID,Type,Source Account,Destination Account,Amount,Status,Channel,Timestamp'];
    const rows = filteredTx.map((t) =>
      `"${t.transactionId}","${t.type}","${t.sourceAccountId || ''}","${t.destinationAccountId || ''}","${t.amount}","${t.status}","${t.channel}","${t.createdAt}"`
    );
    const blob = new Blob([headers.concat(rows).join('\n')], { type: 'text/csv;charset=utf-8;' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `my-transactions-${new Date().toISOString().slice(0, 10)}.csv`;
    link.click();
    URL.revokeObjectURL(url);
  };

  const filteredTx = transactions.filter((t) => {
    const matchesType = txTypeFilter === 'ALL' || t.type === txTypeFilter;
    const q = txSearch.trim().toLowerCase();
    const matchesSearch =
      !q ||
      (t.transactionId || '').toLowerCase().includes(q) ||
      (t.sourceAccountId || '').toLowerCase().includes(q) ||
      (t.destinationAccountId || '').toLowerCase().includes(q) ||
      (t.status || '').toLowerCase().includes(q);
    return matchesType && matchesSearch;
  });

  const accTotalPages = Math.ceil(accounts.length / accPageSize);
  const safeAccPage = accTotalPages === 0 ? 0 : Math.min(accPage, accTotalPages - 1);
  const pagedAccounts = accounts.slice(safeAccPage * accPageSize, (safeAccPage + 1) * accPageSize);

  const appTotalPages = Math.ceil(requests.length / appPageSize);
  const safeAppPage = appTotalPages === 0 ? 0 : Math.min(appPage, appTotalPages - 1);
  const pagedRequests = requests.slice(safeAppPage * appPageSize, (safeAppPage + 1) * appPageSize);

  const txTotalPages = Math.ceil(filteredTx.length / txPageSize);
  const safeTxPage = txTotalPages === 0 ? 0 : Math.min(txPage, txTotalPages - 1);
  const pagedTx = filteredTx.slice(safeTxPage * txPageSize, (safeTxPage + 1) * txPageSize);

  const txVolumeByType = ['DEPOSIT', 'WITHDRAWAL', 'TRANSFER'].map((type) => ({
    label: type,
    value: transactions
      .filter((t) => t.type === type && t.status === 'SUCCESS')
      .reduce((acc, t) => acc + Number(t.amount || 0), 0),
  }));

  const navSections = [
    {
      title: 'Personal Banking',
      items: [
        { id: 'overview', label: 'Overview', icon: LayoutGrid },
        { id: 'accounts', label: 'My Accounts', icon: Wallet },
        { id: 'applications', label: 'Account Applications', icon: FilePlus2, badge: pendingReqCount },
        { id: 'transactions', label: 'My Transactions', icon: ArrowLeftRight },
        { id: 'profile', label: 'Profile & KYC', icon: UserCheck },
      ],
    },
  ];

  const pageTitle = {
    overview: 'Customer Banking Overview',
    accounts: 'My Linked Bank Accounts',
    applications: 'Account Opening Applications',
    transactions: 'My Transaction History',
    profile: 'Customer Profile & Verification',
  }[tab];

  return (
    <div className="app-shell">
      <Sidebar
        user={profile}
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
              <h1 style={{ margin: 0, fontSize: '1.15rem', fontWeight: 800 }}>{pageTitle}</h1>
              <div style={{ fontSize: '0.78rem', color: 'var(--text-sub)' }}>
                Customer ID: <strong className="mono">{profile?.customerId}</strong> &bull; Strictly isolated personal accounts
              </div>
            </div>
          </div>

          <div className="toolbar">
            <button type="button" className="btn btn-secondary btn-sm" onClick={onToggleTheme}>
              {theme === 'dark' ? <><Sun size={15} /> Light</> : <><Moon size={15} /> Dark</>}
            </button>
            <button type="button" className="btn btn-secondary btn-sm" onClick={() => loadData(false)} disabled={loading}>
              <RefreshCw size={14} className={loading ? 'spinner' : ''} /> Refresh
            </button>
            <button type="button" className="btn btn-secondary btn-sm" onClick={() => setShowReqModal(true)}>
              <PlusCircle size={15} /> Request Account
            </button>
            <button type="button" className="btn btn-emerald btn-sm" onClick={() => openTxModal('DEPOSIT')} disabled={activeAccounts.length === 0}>
              <ArrowDownCircle size={15} /> Deposit
            </button>
            <button type="button" className="btn btn-amber btn-sm" onClick={() => openTxModal('WITHDRAWAL')} disabled={activeAccounts.length === 0}>
              <ArrowUpCircle size={15} /> Withdraw
            </button>
            <button type="button" className="btn btn-primary btn-sm" onClick={() => openTxModal('TRANSFER')} disabled={activeAccounts.length === 0}>
              <Send size={15} /> Transfer
            </button>
          </div>
        </header>

        <main className="page-content">
          {profile?.status === 'PENDING' && (
            <div className="alert alert-warning">
              <AlertTriangle size={18} style={{ flexShrink: 0 }} />
              <div>
                <strong>KYC Verification Pending:</strong> Your customer profile is awaiting administrator verification. You can submit a bank account request now; once approved, your account will be activated.
              </div>
            </div>
          )}

          {frozenAccounts.length > 0 && (
            <div className="alert alert-error">
              <AlertTriangle size={18} style={{ flexShrink: 0 }} />
              <div>
                <strong>Frozen Account Notice:</strong> Account(s){' '}
                <span className="mono">{frozenAccounts.map((a) => a.accountId).join(', ')}</span>{' '}
                {frozenAccounts.length === 1 ? 'is' : 'are'} currently <strong>FROZEN</strong> by an administrator. Deposits, withdrawals, and transfers on frozen accounts are blocked.
              </div>
            </div>
          )}

          {tab === 'overview' && (
            <>
              <div className="kpi-grid">
                <div className="kpi-card">
                  <div className="kpi-top">
                    <span>Total Available Balance</span>
                    <div className="kpi-icon" style={{ background: 'var(--blue-bg)', color: 'var(--accent-blue)' }}>
                      <Wallet size={18} />
                    </div>
                  </div>
                  <div className="kpi-value tabular">{formatINR(totalBalance)}</div>
                  <div className="kpi-sub">Across {accounts.length} linked account(s)</div>
                </div>

                <div className="kpi-card">
                  <div className="kpi-top">
                    <span>Active Accounts</span>
                    <div className="kpi-icon" style={{ background: 'var(--emerald-bg)', color: 'var(--emerald)' }}>
                      <CheckCircle2 size={18} />
                    </div>
                  </div>
                  <div className="kpi-value tabular">{activeAccounts.length}</div>
                  <div className="kpi-sub">{accounts.length - activeAccounts.length} frozen / inactive</div>
                </div>

                <div className="kpi-card">
                  <div className="kpi-top">
                    <span>Pending Applications</span>
                    <div className="kpi-icon" style={{ background: 'var(--amber-bg)', color: 'var(--amber)' }}>
                      <Clock size={18} />
                    </div>
                  </div>
                  <div className="kpi-value tabular">{pendingReqCount}</div>
                  <div className="kpi-sub">Awaiting admin approval</div>
                </div>

                <div className="kpi-card">
                  <div className="kpi-top">
                    <span>My Transactions</span>
                    <div className="kpi-icon" style={{ background: 'var(--blue-bg)', color: 'var(--accent-indigo)' }}>
                      <ArrowLeftRight size={18} />
                    </div>
                  </div>
                  <div className="kpi-value tabular">{transactions.length}</div>
                  <div className="kpi-sub">
                    {transactions.filter((t) => t.status === 'SUCCESS').length} settled
                  </div>
                </div>
              </div>

              <div className="grid-2">
                <div className="panel">
                  <div className="panel-header">
                    <div>
                      <h3 className="panel-title">My Linked Accounts</h3>
                      <p className="panel-subtitle">Only accounts owned by {profile?.fullName} ({profile?.customerId})</p>
                    </div>
                    <button type="button" className="btn btn-secondary btn-sm" onClick={() => setTab('accounts')}>
                      Manage All
                    </button>
                  </div>

                  {accounts.length === 0 ? (
                    <div className="alert alert-info">
                      <div>
                        You do not have an active bank account yet. Click <strong>Request Account</strong> to apply for a Savings, Current, or Corporate account.
                      </div>
                    </div>
                  ) : (
                    <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
                      {accounts.map((acc) => (
                        <div
                          key={acc.accountId}
                          style={{
                            padding: 14,
                            borderRadius: 12,
                            border: '1px solid var(--border)',
                            background: 'var(--bg-subcard)',
                            display: 'flex',
                            justifyContent: 'space-between',
                            alignItems: 'center',
                            gap: 12,
                            flexWrap: 'wrap',
                          }}
                        >
                          <div>
                            <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                              <strong className="mono">{acc.accountId}</strong>
                              <span className={`badge badge-${acc.accountType}`}>{acc.accountType}</span>
                              <span className={`badge badge-${acc.status}`}>{acc.status}</span>
                            </div>
                            <div style={{ fontSize: '0.78rem', color: 'var(--text-sub)', marginTop: 4 }}>
                              Opened {formatDateTime(acc.createdAt)}
                            </div>
                          </div>
                          <div style={{ textAlign: 'right' }}>
                            <div className="tabular" style={{ fontSize: '1.12rem', fontWeight: 800 }}>
                              {formatINR(acc.balance)}
                            </div>
                            {acc.status === 'ACTIVE' ? (
                              <div style={{ display: 'flex', gap: 6, marginTop: 6 }}>
                                <button type="button" className="btn btn-emerald btn-sm" onClick={() => openTxModal('DEPOSIT', acc.accountId)}>
                                  + Deposit
                                </button>
                                <button type="button" className="btn btn-primary btn-sm" onClick={() => openTxModal('TRANSFER', acc.accountId)}>
                                  Transfer
                                </button>
                              </div>
                            ) : (
                              <div style={{ fontSize: '0.76rem', color: 'var(--rose)', marginTop: 4 }}>
                                Transactions disabled ({acc.status})
                              </div>
                            )}
                          </div>
                        </div>
                      ))}
                    </div>
                  )}
                </div>

                <div className="panel">
                  <div className="panel-header">
                    <div>
                      <h3 className="panel-title">Settled Volume by Transaction Type</h3>
                      <p className="panel-subtitle">Aggregated across your personal accounts</p>
                    </div>
                  </div>
                  <SimpleBarChart data={txVolumeByType} valueFormatter={(v) => formatINR(v)} />
                </div>
              </div>

              <div className="panel">
                <div className="panel-header">
                  <div>
                    <h3 className="panel-title">Recent Transactions</h3>
                    <p className="panel-subtitle">Latest activity on your accounts</p>
                  </div>
                  <button type="button" className="btn btn-secondary btn-sm" onClick={() => setTab('transactions')}>
                    View Full Ledger
                  </button>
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
                        <th>Date</th>
                      </tr>
                    </thead>
                    <tbody>
                      {transactions.slice(0, 6).map((t) => (
                        <tr key={t.transactionId}>
                          <td className="mono">{t.transactionId}</td>
                          <td><span className={`badge badge-${t.type}`}>{t.type}</span></td>
                          <td className="mono">{t.sourceAccountId || '—'}</td>
                          <td className="mono">{t.destinationAccountId || '—'}</td>
                          <td className="tabular" style={{ fontWeight: 700 }}>{formatINR(t.amount)}</td>
                          <td><span className={`badge badge-${t.status}`}>{t.status}</span></td>
                          <td style={{ color: 'var(--text-sub)' }}>{formatDateTime(t.createdAt)}</td>
                        </tr>
                      ))}
                      {transactions.length === 0 && (
                        <tr>
                          <td colSpan={7} style={{ textAlign: 'center', color: 'var(--text-muted)', padding: 24 }}>
                            No transactions recorded yet.
                          </td>
                        </tr>
                      )}
                    </tbody>
                  </table>
                </div>
              </div>
            </>
          )}

          {tab === 'accounts' && (
            <div className="panel">
              <div className="panel-header">
                <div>
                  <h3 className="panel-title">My Linked Bank Accounts ({accounts.length})</h3>
                  <p className="panel-subtitle">Customer-isolated view — only accounts linked to {profile?.customerId} are visible</p>
                </div>
                <button type="button" className="btn btn-primary" onClick={() => setShowReqModal(true)}>
                  <PlusCircle size={16} /> Request New Bank Account
                </button>
              </div>
              <div className="table-wrap">
                <table className="table">
                  <thead>
                    <tr>
                      <th>Account Number</th>
                      <th>Account Type</th>
                      <th>Available Balance</th>
                      <th>Status</th>
                      <th>Opened Date</th>
                      <th>Actions</th>
                    </tr>
                  </thead>
                  <tbody>
                    {pagedAccounts.map((acc) => (
                      <tr key={acc.accountId}>
                        <td className="mono" style={{ fontWeight: 800 }}>{acc.accountId}</td>
                        <td><span className={`badge badge-${acc.accountType}`}>{acc.accountType}</span></td>
                        <td className="tabular" style={{ fontWeight: 800 }}>{formatINR(acc.balance)}</td>
                        <td><span className={`badge badge-${acc.status}`}>{acc.status}</span></td>
                        <td style={{ color: 'var(--text-sub)' }}>{formatDateTime(acc.createdAt)}</td>
                        <td>
                          {acc.status === 'ACTIVE' ? (
                            <div className="toolbar">
                              <button type="button" className="btn btn-emerald btn-sm" onClick={() => openTxModal('DEPOSIT', acc.accountId)}>
                                Deposit
                              </button>
                              <button type="button" className="btn btn-amber btn-sm" onClick={() => openTxModal('WITHDRAWAL', acc.accountId)}>
                                Withdraw
                              </button>
                              <button type="button" className="btn btn-primary btn-sm" onClick={() => openTxModal('TRANSFER', acc.accountId)}>
                                Transfer
                              </button>
                            </div>
                          ) : (
                            <span style={{ fontSize: '0.78rem', color: 'var(--text-muted)' }}>Transactions disabled ({acc.status})</span>
                          )}
                        </td>
                      </tr>
                    ))}
                    {accounts.length === 0 && (
                      <tr>
                        <td colSpan={6} style={{ textAlign: 'center', color: 'var(--text-muted)', padding: 28 }}>
                          No accounts linked yet. Submit a new account request to get started.
                        </td>
                      </tr>
                    )}
                  </tbody>
                </table>
              </div>

              <div className="pagination">
                <span>
                  Showing {pagedAccounts.length} of {accounts.length} accounts (Page {accTotalPages === 0 ? 0 : safeAccPage + 1} of {accTotalPages})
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

          {tab === 'applications' && (
            <div className="panel">
              <div className="panel-header">
                <div>
                  <h3 className="panel-title">My Account Opening Applications</h3>
                  <p className="panel-subtitle">Track approval status, assigned account numbers, and administrator feedback</p>
                </div>
                <button type="button" className="btn btn-primary" onClick={() => setShowReqModal(true)}>
                  <PlusCircle size={16} /> New Account Application
                </button>
              </div>
              <div className="table-wrap">
                <table className="table">
                  <thead>
                    <tr>
                      <th>Request ID</th>
                      <th>Account Type</th>
                      <th>Initial Deposit</th>
                      <th>Purpose</th>
                      <th>Status</th>
                      <th>Assigned Account #</th>
                      <th>Review Notes / Reason</th>
                      <th>Requested Date</th>
                    </tr>
                  </thead>
                  <tbody>
                    {pagedRequests.map((r) => (
                      <tr key={r.requestId}>
                        <td className="mono" style={{ fontWeight: 700 }}>{r.requestId}</td>
                        <td><span className={`badge badge-${r.accountType}`}>{r.accountType}</span></td>
                        <td className="tabular">{formatINR(r.initialDeposit)}</td>
                        <td style={{ color: 'var(--text-sub)' }}>{r.purpose || '—'}</td>
                        <td><span className={`badge badge-${r.status}`}>{r.status}</span></td>
                        <td className="mono" style={{ fontWeight: 700, color: 'var(--emerald)' }}>
                          {r.assignedAccountId || 'Pending Assignment'}
                        </td>
                        <td style={{ color: r.status === 'REJECTED' ? 'var(--rose)' : 'var(--text-sub)' }}>
                          {r.status === 'REJECTED'
                            ? r.rejectionReason || 'Rejected'
                            : r.status === 'APPROVED'
                            ? 'Approved & Activated'
                            : 'Awaiting Admin Review'}
                        </td>
                        <td style={{ color: 'var(--text-sub)' }}>{formatDateTime(r.requestedAt)}</td>
                      </tr>
                    ))}
                    {requests.length === 0 && (
                      <tr>
                        <td colSpan={8} style={{ textAlign: 'center', color: 'var(--text-muted)', padding: 28 }}>
                          You have not submitted any account opening requests.
                        </td>
                      </tr>
                    )}
                  </tbody>
                </table>
              </div>

              <div className="pagination">
                <span>
                  Showing {pagedRequests.length} of {requests.length} applications (Page {appTotalPages === 0 ? 0 : safeAppPage + 1} of {appTotalPages})
                </span>
                <div className="toolbar">
                  <button type="button" className="btn btn-secondary btn-sm" disabled={safeAppPage <= 0} onClick={() => setAppPage((p) => Math.max(0, p - 1))}>
                    <ChevronLeft size={14} /> Prev
                  </button>
                  <button type="button" className="btn btn-secondary btn-sm" disabled={safeAppPage + 1 >= appTotalPages} onClick={() => setAppPage((p) => p + 1)}>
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
                  <h3 className="panel-title">My Transaction History ({filteredTx.length})</h3>
                  <p className="panel-subtitle">Chronological ledger of deposits, withdrawals, transfers, and failed attempts</p>
                </div>
                <div className="toolbar">
                  <input
                    className="input"
                    style={{ width: 220 }}
                    placeholder="Search ID or account..."
                    value={txSearch}
                    onChange={(e) => {
                      setTxSearch(e.target.value);
                      setTxPage(0);
                    }}
                  />
                  {['ALL', 'DEPOSIT', 'WITHDRAWAL', 'TRANSFER'].map((f) => (
                    <button
                      key={f}
                      type="button"
                      className={`btn btn-sm ${txTypeFilter === f ? 'btn-primary' : 'btn-secondary'}`}
                      onClick={() => {
                        setTxTypeFilter(f);
                        setTxPage(0);
                      }}
                    >
                      {f}
                    </button>
                  ))}
                  <button type="button" className="btn btn-emerald btn-sm" onClick={exportTransactionsCsv}>
                    <Download size={14} /> Export CSV
                  </button>
                </div>
              </div>
              <div className="table-wrap">
                <table className="table">
                  <thead>
                    <tr>
                      <th>Transaction ID</th>
                      <th>Type</th>
                      <th>Source Account</th>
                      <th>Destination Account</th>
                      <th>Amount</th>
                      <th>Status</th>
                      <th>Channel</th>
                      <th>Timestamp</th>
                    </tr>
                  </thead>
                  <tbody>
                    {pagedTx.map((t) => (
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
                    {filteredTx.length === 0 && (
                      <tr>
                        <td colSpan={8} style={{ textAlign: 'center', color: 'var(--text-muted)', padding: 28 }}>
                          No matching transactions found.
                        </td>
                      </tr>
                    )}
                  </tbody>
                </table>
              </div>

              <div className="pagination">
                <span>
                  Showing {pagedTx.length} of {filteredTx.length} transactions (Page {txTotalPages === 0 ? 0 : safeTxPage + 1} of {txTotalPages})
                </span>
                <div className="toolbar">
                  <button type="button" className="btn btn-secondary btn-sm" disabled={safeTxPage <= 0} onClick={() => setTxPage((p) => Math.max(0, p - 1))}>
                    <ChevronLeft size={14} /> Prev
                  </button>
                  <button type="button" className="btn btn-secondary btn-sm" disabled={safeTxPage + 1 >= txTotalPages} onClick={() => setTxPage((p) => p + 1)}>
                    Next <ChevronRight size={14} />
                  </button>
                </div>
              </div>
            </div>
          )}

          {tab === 'profile' && (
            <div className="panel" style={{ maxWidth: 680 }}>
              <div className="panel-header">
                <div>
                  <h3 className="panel-title">Customer Profile &amp; KYC Verification</h3>
                  <p className="panel-subtitle">Verified identity metadata stored in CoreBank Master Ledger</p>
                </div>
                <span className={`badge badge-${profile?.status}`}>{profile?.status}</span>
              </div>
              <div style={{ display: 'grid', gap: 12 }}>
                {[
                  ['Customer ID', profile?.customerId],
                  ['Full Name', profile?.fullName],
                  ['Email Address', profile?.email],
                  ['Phone Number', profile?.phone],
                  ['Role', profile?.role],
                  ['Account Status', profile?.status],
                  ['KYC Verification', profile?.kycStatus],
                  ['Member Since', formatDateTime(profile?.createdAt)],
                ].map(([label, val]) => (
                  <div
                    key={label}
                    style={{
                      display: 'flex',
                      justifyContent: 'space-between',
                      padding: '10px 14px',
                      borderRadius: 10,
                      background: 'var(--bg-subcard)',
                      border: '1px solid var(--border)',
                    }}
                  >
                    <span style={{ color: 'var(--text-sub)', fontSize: '0.86rem' }}>{label}</span>
                    <strong style={{ fontSize: '0.88rem' }}>{val || '—'}</strong>
                  </div>
                ))}
              </div>
            </div>
          )}
        </main>
      </div>

      {/* TRANSACTION MODAL */}
      {showTxModal && (
        <div className="modal-backdrop" onClick={() => !txBusy && setShowTxModal(false)}>
          <div className="modal-card" onClick={(e) => e.stopPropagation()}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 16 }}>
              <h3 style={{ margin: 0 }}>New {txType}</h3>
              <button type="button" className="btn btn-secondary btn-sm" onClick={() => setShowTxModal(false)} disabled={txBusy}>
                <X size={15} />
              </button>
            </div>

            <div className="segmented-tabs" style={{ gridTemplateColumns: '1fr 1fr 1fr', marginBottom: 18 }}>
              {['DEPOSIT', 'WITHDRAWAL', 'TRANSFER'].map((t) => (
                <button
                  key={t}
                  type="button"
                  className={`segmented-tab ${txType === t ? 'active' : ''}`}
                  onClick={() => switchTxType(t)}
                >
                  {t}
                </button>
              ))}
            </div>

            <form onSubmit={handleTransactionSubmit}>
              {txType !== 'DEPOSIT' && (
                <div className="form-group">
                  <label className="field-label">Source Account (Your Account)</label>
                  <select
                    className="select"
                    value={srcAccount}
                    onChange={(e) => syncModalFields(txType, e.target.value, activeAccounts)}
                    required
                  >
                    {activeAccounts.map((a) => (
                      <option key={a.accountId} value={a.accountId}>
                        {a.accountId} ({a.accountType}) — {formatINR(a.balance)}
                      </option>
                    ))}
                  </select>
                </div>
              )}

              {txType === 'DEPOSIT' && (
                <div className="form-group">
                  <label className="field-label">Destination Account (Your Account)</label>
                  <select className="select" value={destAccount} onChange={(e) => setDestAccount(e.target.value)} required>
                    {activeAccounts.map((a) => (
                      <option key={a.accountId} value={a.accountId}>
                        {a.accountId} ({a.accountType}) — {formatINR(a.balance)}
                      </option>
                    ))}
                  </select>
                </div>
              )}

              {txType === 'TRANSFER' && (
                <>
                  <div className="form-group">
                    <label className="field-label">Transfer Target</label>
                    <div style={{ display: 'flex', gap: 8 }}>
                      <button
                        type="button"
                        className={`btn btn-sm ${destMode === 'OWN' ? 'btn-primary' : 'btn-secondary'}`}
                        onClick={() => {
                          setDestMode('OWN');
                          const other = activeAccounts.find((a) => a.accountId !== srcAccount)?.accountId || '';
                          setDestAccount(other);
                        }}
                      >
                        Between My Accounts
                      </button>
                      <button
                        type="button"
                        className={`btn btn-sm ${destMode === 'EXTERNAL' ? 'btn-primary' : 'btn-secondary'}`}
                        onClick={() => {
                          setDestMode('EXTERNAL');
                          setDestAccount('');
                        }}
                      >
                        Enter Beneficiary Account #
                      </button>
                    </div>
                  </div>

                  <div className="form-group">
                    <label className="field-label">Destination Account Number</label>
                    {destMode === 'OWN' && activeAccounts.length > 1 ? (
                      <select className="select" value={destAccount} onChange={(e) => setDestAccount(e.target.value)} required>
                        {activeAccounts
                          .filter((a) => a.accountId !== srcAccount)
                          .map((a) => (
                            <option key={a.accountId} value={a.accountId}>
                              {a.accountId} ({a.accountType}) — {formatINR(a.balance)}
                            </option>
                          ))}
                      </select>
                    ) : (
                      <input
                        className="input mono"
                        placeholder="e.g. ACC2004"
                        value={destAccount}
                        onChange={(e) => setDestAccount(e.target.value.toUpperCase())}
                        required
                      />
                    )}
                  </div>
                </>
              )}

              <div className="form-group">
                <label className="field-label">
                  <span>Amount (₹ INR)</span>
                  <span>Min ₹0.01</span>
                </label>
                <input
                  type="number"
                  step="0.01"
                  min="0.01"
                  className="input tabular"
                  placeholder="0.00"
                  value={txAmount}
                  onChange={(e) => setTxAmount(e.target.value)}
                  required
                />
              </div>

              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 10, marginTop: 18 }}>
                <button type="button" className="btn btn-secondary" onClick={() => setShowTxModal(false)} disabled={txBusy}>
                  Cancel
                </button>
                <button type="submit" className="btn btn-primary" disabled={txBusy}>
                  {txBusy && <span className="spinner" />}
                  {txBusy ? 'Processing...' : `Confirm ${txType}`}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* REQUEST NEW ACCOUNT MODAL */}
      {showReqModal && (
        <div className="modal-backdrop" onClick={() => !reqBusy && setShowReqModal(false)}>
          <div className="modal-card" onClick={(e) => e.stopPropagation()}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 14 }}>
              <h3 style={{ margin: 0 }}>Request New Bank Account</h3>
              <button type="button" className="btn btn-secondary btn-sm" onClick={() => setShowReqModal(false)} disabled={reqBusy}>
                <X size={15} />
              </button>
            </div>
            <p style={{ margin: '0 0 16px', fontSize: '0.84rem', color: 'var(--text-sub)' }}>
              Your request will start in <strong>PENDING</strong> status. An administrator will review it and assign a unique account number upon approval.
            </p>
            <form onSubmit={handleAccountRequestSubmit}>
              <div className="form-group">
                <label className="field-label">Account Type</label>
                <select className="select" value={reqType} onChange={(e) => setReqType(e.target.value)}>
                  <option value="SAVINGS">SAVINGS — Personal Savings Account</option>
                  <option value="CURRENT">CURRENT — Business / Operating Account</option>
                  <option value="CORPORATE">CORPORATE — Institutional Treasury</option>
                </select>
              </div>

              <div className="form-group">
                <label className="field-label">Requested Initial Deposit (₹ INR)</label>
                <input
                  type="number"
                  min="0"
                  step="0.01"
                  className="input tabular"
                  value={reqDeposit}
                  onChange={(e) => setReqDeposit(e.target.value)}
                  required
                />
              </div>

              <div className="form-group">
                <label className="field-label">Account Purpose</label>
                <input
                  type="text"
                  className="input"
                  placeholder="e.g. Salary savings, Vendor disbursements..."
                  value={reqPurpose}
                  onChange={(e) => setReqPurpose(e.target.value)}
                />
              </div>

              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 10, marginTop: 18 }}>
                <button type="button" className="btn btn-secondary" onClick={() => setShowReqModal(false)} disabled={reqBusy}>
                  Cancel
                </button>
                <button type="submit" className="btn btn-primary" disabled={reqBusy}>
                  {reqBusy && <span className="spinner" />}
                  Submit Application
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
