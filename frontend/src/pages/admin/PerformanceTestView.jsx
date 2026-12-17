import { useState, useEffect, useRef, useCallback } from 'react';
import {
  Play, Activity, CheckCircle2, XCircle, Clock, Zap, Timer, Gauge,
  TrendingUp, ShieldCheck, RefreshCw, ChevronLeft, ChevronRight
} from 'lucide-react';
import api, { extractErrorMessage, formatDateTime, getStoredSession } from '../../api/client';
import { LivePerformanceChart, DonutBreakdown } from '../../components/Charts';
import ConfirmDialog from '../../components/ConfirmDialog';

export default function PerformanceTestView({ notify, onCompleted }) {
  const [threads, setThreads] = useState(20);
  const [currentRun, setCurrentRun] = useState(null);
  const [history, setHistory] = useState([]);
  const [histPage, setHistPage] = useState(0);
  const histPageSize = 8;
  const [loadingHistory, setLoadingHistory] = useState(false);
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [starting, setStarting] = useState(false);

  const eventSourceRef = useRef(null);
  const pollTimerRef = useRef(null);

  const cleanupStreams = useCallback(() => {
    if (eventSourceRef.current) {
      eventSourceRef.current.close();
      eventSourceRef.current = null;
    }
    if (pollTimerRef.current) {
      clearInterval(pollTimerRef.current);
      pollTimerRef.current = null;
    }
  }, []);

  const loadHistory = useCallback(async () => {
    setLoadingHistory(true);
    try {
      const res = await api.get('/admin/performance-tests');
      setHistory(res.data || []);
    } catch (err) {
      notify('error', 'Failed to Load Benchmark History', extractErrorMessage(err));
    } finally {
      setLoadingHistory(false);
    }
  }, [notify]);

  useEffect(() => {
    loadHistory();
    return () => cleanupStreams();
  }, [loadHistory, cleanupStreams]);

  const attachLiveUpdates = useCallback((runId) => {
    cleanupStreams();
    const token = getStoredSession()?.token || '';

    const handleSnapshot = (data) => {
      setCurrentRun(data);
      if (data.status === 'COMPLETED' || data.status === 'FAILED') {
        cleanupStreams();
        loadHistory();
        onCompleted?.();
        if (data.status === 'COMPLETED') {
          notify(
            'success',
            '50,000 Transaction Benchmark Completed',
            `${Number(data.successfulTransactions).toLocaleString('en-IN')} succeeded, ${Number(data.failedTransactions).toLocaleString('en-IN')} failed in ${(data.processingTimeMs / 1000).toFixed(2)}s (${data.tps} TPS).`
          );
        } else {
          notify('error', 'Benchmark Failed', data.summary || 'Benchmark execution failed.');
        }
      }
    };

    try {
      const es = new EventSource(`/api/admin/performance-tests/${runId}/stream?token=${encodeURIComponent(token)}`);
      eventSourceRef.current = es;
      es.addEventListener('progress', (event) => {
        try {
          handleSnapshot(JSON.parse(event.data));
        } catch {}
      });
      es.onerror = () => {
        // Fallback smoothly to polling if SSE closes early
        if (eventSourceRef.current) {
          eventSourceRef.current.close();
          eventSourceRef.current = null;
        }
      };
    } catch {}

    pollTimerRef.current = setInterval(async () => {
      try {
        const res = await api.get(`/admin/performance-tests/${runId}/status`);
        handleSnapshot(res.data);
      } catch {}
    }, 800);
  }, [cleanupStreams, loadHistory, notify, onCompleted]);

  const start50kTest = async () => {
    setStarting(true);
    try {
      const res = await api.post('/admin/performance-tests/start', null, {
        params: { totalTransactions: 50000, threads },
      });
      setConfirmOpen(false);
      setCurrentRun(res.data);
      notify('info', 'Benchmark Started', `Run ${res.data.runId} is executing 50,000 real SQL transactions across ${threads} threads.`);
      attachLiveUpdates(res.data.runId);
    } catch (err) {
      notify('error', 'Unable to Start Test', extractErrorMessage(err));
    } finally {
      setStarting(false);
    }
  };

  const isRunning = currentRun?.status === 'RUNNING';
  const r = currentRun || {
    totalTransactions: 0,
    completedTransactions: 0,
    successfulTransactions: 0,
    failedTransactions: 0,
    pendingTransactions: 0,
    processingTimeMs: 0,
    tps: 0,
    avgResponseTimeMs: 0,
    minResponseTimeMs: 0,
    maxResponseTimeMs: 0,
    successRate: 0,
    failureRate: 0,
    progressPercent: 0,
    status: 'IDLE',
    timeline: [],
  };

  const metricsCards = [
    { label: '1. Total Transactions', value: Number(r.totalTransactions).toLocaleString('en-IN'), icon: Activity, color: 'var(--accent-blue)' },
    { label: '2. Successful Transactions', value: Number(r.successfulTransactions).toLocaleString('en-IN'), icon: CheckCircle2, color: 'var(--emerald)' },
    { label: '3. Failed Transactions', value: Number(r.failedTransactions).toLocaleString('en-IN'), icon: XCircle, color: 'var(--rose)' },
    { label: '4. Pending Transactions', value: Number(r.pendingTransactions).toLocaleString('en-IN'), icon: Clock, color: 'var(--amber)' },
    { label: '5. Processing Time', value: `${(Number(r.processingTimeMs || 0) / 1000).toFixed(2)} s (${r.processingTimeMs} ms)`, icon: Timer, color: 'var(--accent-indigo)' },
    { label: '6. Transactions / Sec (TPS)', value: `${Number(r.tps || 0).toLocaleString('en-IN')} tx/s`, icon: Zap, color: 'var(--emerald)' },
    { label: '7. Avg Response Time', value: `${Number(r.avgResponseTimeMs || 0).toFixed(3)} ms`, icon: Gauge, color: 'var(--accent-cyan)' },
    { label: '8. Min Response Time', value: `${Number(r.minResponseTimeMs || 0).toFixed(3)} ms`, icon: TrendingUp, color: 'var(--emerald)' },
    { label: '9. Max Response Time', value: `${Number(r.maxResponseTimeMs || 0).toFixed(3)} ms`, icon: TrendingUp, color: 'var(--amber)' },
    { label: '10. Success Rate', value: `${Number(r.successRate || 0).toFixed(2)}%`, icon: CheckCircle2, color: 'var(--emerald)' },
    { label: '11. Failure Rate', value: `${Number(r.failureRate || 0).toFixed(2)}%`, icon: XCircle, color: 'var(--rose)' },
  ];

  const histTotalPages = Math.ceil(history.length / histPageSize);
  const safeHistPage = histTotalPages === 0 ? 0 : Math.min(histPage, histTotalPages - 1);
  const pagedHistory = history.slice(safeHistPage * histPageSize, (safeHistPage + 1) * histPageSize);

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 18 }}>
      <div className="panel">
        <div className="panel-header">
          <div>
            <h3 className="panel-title">50,000 Transaction Multi-Threaded Performance Benchmark</h3>
            <p className="panel-subtitle">
              Executes 50,000 real ACID transactions through Spring Boot &amp; MySQL 8.0 using isolated test accounts (<code>PERF-ACC-*</code>). Real customer balances are untouched.
            </p>
          </div>
          <div className="toolbar">
            {/* Matches the required 1 / 5 / 10 / 20 worker thread benchmark comparison points */}
            <label style={{ fontSize: '0.82rem', fontWeight: 600, color: 'var(--text-sub)' }}>
              Worker Threads:
            </label>
            <select
              className="select"
              style={{ width: 155 }}
              value={threads}
              onChange={(e) => setThreads(Number(e.target.value))}
              disabled={isRunning}
            >
              <option value={1}>1 Worker Thread</option>
              <option value={5}>5 Worker Threads</option>
              <option value={10}>10 Worker Threads</option>
              <option value={20}>20 Worker Threads</option>
            </select>
            <button
              type="button"
              className="btn btn-primary"
              onClick={() => setConfirmOpen(true)}
              disabled={isRunning || starting}
            >
              {isRunning ? <span className="spinner" /> : <Play size={16} />}
              {isRunning ? 'Processing 50,000 Transactions...' : 'Run 50,000 Transactions'}
            </button>
          </div>
        </div>

        {/* Live Progress Bar */}
        <div style={{ padding: 16, borderRadius: 14, background: 'var(--bg-subcard)', border: '1px solid var(--border)' }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 8, flexWrap: 'wrap', gap: 8 }}>
            <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
              <span className={`badge badge-${r.status}`}>{r.status}</span>
              <strong className="mono">{r.runId || 'READY'}</strong>
              <span style={{ fontSize: '0.82rem', color: 'var(--text-sub)' }}>
                {Number(r.completedTransactions).toLocaleString('en-IN')} / {Number(r.totalTransactions || 50000).toLocaleString('en-IN')} processed
              </span>
            </div>
            <strong className="tabular" style={{ fontSize: '1.05rem' }}>{Number(r.progressPercent || 0).toFixed(1)}%</strong>
          </div>
          <div className="progress-track">
            <div className="progress-fill" style={{ width: `${Math.min(100, Number(r.progressPercent || 0))}%` }} />
          </div>

          {r.status === 'COMPLETED' && (
            <div className="alert alert-success" style={{ marginTop: 14 }}>
              <ShieldCheck size={18} style={{ flexShrink: 0 }} />
              <div>
                <strong>Final Performance Summary:</strong> {r.summary}
              </div>
            </div>
          )}
        </div>
      </div>

      {/* All 11 Performance Metrics Cards */}
      <div className="kpi-grid">
        {metricsCards.map((m) => {
          const Icon = m.icon;
          return (
            <div className="kpi-card" key={m.label}>
              <div className="kpi-top">
                <span>{m.label}</span>
                <Icon size={16} color={m.color} />
              </div>
              <div className="kpi-value tabular" style={{ fontSize: '1.28rem' }}>{m.value}</div>
            </div>
          );
        })}
      </div>

      {/* Live Charts */}
      <div className="grid-2">
        <div className="panel">
          <div className="panel-header">
            <div>
              <h3 className="panel-title">Real-Time Throughput (TPS)</h3>
              <p className="panel-subtitle">Live transactions per second streamed via SSE</p>
            </div>
          </div>
          <LivePerformanceChart points={r.timeline || []} metric="tps" color="#2563eb" unit="TPS" />
        </div>

        <div className="panel">
          <div className="panel-header">
            <div>
              <h3 className="panel-title">Outcome Breakdown &amp; Average Latency</h3>
              <p className="panel-subtitle">Settled vs intentionally rejected/failed validation checks</p>
            </div>
          </div>
          <DonutBreakdown
            centerLabel="Success %"
            centerValue={`${Number(r.successRate || 0).toFixed(1)}%`}
            segments={[
              { label: 'Successful', value: r.successfulTransactions || 0, color: '#10b981' },
              { label: 'Failed / Rolled Back', value: r.failedTransactions || 0, color: '#f43f5e' },
              { label: 'Pending', value: r.pendingTransactions || 0, color: '#f59e0b' },
            ]}
          />
          <div style={{ marginTop: 14 }}>
            <LivePerformanceChart points={r.timeline || []} metric="avgMs" color="#10b981" unit="ms" />
          </div>
        </div>
      </div>

      {/* Saved SQL History Table */}
      <div className="panel">
        <div className="panel-header">
          <div>
            <h3 className="panel-title">Historical Performance Test Runs (SQL Persisted)</h3>
            <p className="panel-subtitle">Previous 50,000-transaction benchmark reports stored in MySQL</p>
          </div>
          <button type="button" className="btn btn-secondary btn-sm" onClick={loadHistory} disabled={loadingHistory}>
            <RefreshCw size={14} className={loadingHistory ? 'spinner' : ''} /> Refresh History
          </button>
        </div>

        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr>
                <th>Run ID</th>
                <th>Threads</th>
                <th>Total Tx</th>
                <th>Success</th>
                <th>Failed</th>
                <th>Time (ms)</th>
                <th>TPS</th>
                <th>Avg / Min / Max (ms)</th>
                <th>Success Rate</th>
                <th>Status</th>
                <th>Started</th>
              </tr>
            </thead>
            <tbody>
              {pagedHistory.map((item) => (
                <tr key={item.runId} onClick={() => setCurrentRun({ ...item, timeline: currentRun?.runId === item.runId ? currentRun.timeline : [] })} style={{ cursor: 'pointer' }}>
                  <td className="mono" style={{ fontWeight: 700 }}>{item.runId}</td>
                  <td className="tabular">{item.threadCount}</td>
                  <td className="tabular">{Number(item.totalTransactions).toLocaleString('en-IN')}</td>
                  <td className="tabular" style={{ color: 'var(--emerald)', fontWeight: 700 }}>
                    {Number(item.successfulTransactions).toLocaleString('en-IN')}
                  </td>
                  <td className="tabular" style={{ color: 'var(--rose)' }}>
                    {Number(item.failedTransactions).toLocaleString('en-IN')}
                  </td>
                  <td className="tabular">{Number(item.processingTimeMs).toLocaleString('en-IN')}</td>
                  <td className="tabular" style={{ fontWeight: 800 }}>{item.tps}</td>
                  <td className="tabular" style={{ fontSize: '0.78rem' }}>
                    {item.avgResponseTimeMs} / {item.minResponseTimeMs} / {item.maxResponseTimeMs}
                  </td>
                  <td className="tabular">{item.successRate}%</td>
                  <td><span className={`badge badge-${item.status}`}>{item.status}</span></td>
                  <td style={{ color: 'var(--text-sub)' }}>{formatDateTime(item.startedAt)}</td>
                </tr>
              ))}
              {history.length === 0 && (
                <tr>
                  <td colSpan={11} style={{ textAlign: 'center', color: 'var(--text-muted)', padding: 28 }}>
                    No benchmark runs recorded yet. Click "Run 50,000 Transactions" to execute your first SQL benchmark.
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>

        <div className="pagination">
          <span>
            Showing {pagedHistory.length} of {history.length} runs (Page {histTotalPages === 0 ? 0 : safeHistPage + 1} of {histTotalPages})
          </span>
          <div className="toolbar">
            <button type="button" className="btn btn-secondary btn-sm" disabled={safeHistPage <= 0} onClick={() => setHistPage((p) => Math.max(0, p - 1))}>
              <ChevronLeft size={14} /> Prev
            </button>
            <button type="button" className="btn btn-secondary btn-sm" disabled={safeHistPage + 1 >= histTotalPages} onClick={() => setHistPage((p) => p + 1)}>
              Next <ChevronRight size={14} />
            </button>
          </div>
        </div>
      </div>

      <ConfirmDialog
        open={confirmOpen}
        title="Execute 50,000 Transaction Benchmark"
        message={`This will spawn ${threads} concurrent Java worker threads and execute 50,000 real database transactions against isolated test accounts (PERF-ACC-*). Real customer balances will not be modified. Proceed?`}
        confirmLabel="Start 50,000 Transactions"
        confirmVariant="primary"
        loading={starting}
        onConfirm={start50kTest}
        onCancel={() => setConfirmOpen(false)}
      />
    </div>
  );
}
