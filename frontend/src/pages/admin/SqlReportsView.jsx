import { useState, useEffect, useCallback } from 'react';
import {
  FileSpreadsheet, Download, RefreshCw, ChevronLeft, ChevronRight, ArrowUpDown, Filter
} from 'lucide-react';
import api, { extractErrorMessage, formatDateTime, getStoredSession } from '../../api/client';
import { SimpleBarChart } from '../../components/Charts';

const REPORT_TYPES = [
  { id: 'top-10-accounts', label: '1. Top 10 Accounts by Transaction Volume' },
  { id: 'failed-by-reason', label: '2. Failed Transactions Grouped by Reason' },
  { id: 'daily-by-type', label: '3. Daily Transaction Amount by Type' },
  { id: 'accounts-over-n', label: '4. Accounts with More Than N Transactions' },
  { id: 'customer-history', label: '5. Complete Transaction History for a Customer' },
];

export default function SqlReportsView({ notify }) {
  const [reportType, setReportType] = useState('top-10-accounts');
  const [startDate, setStartDate] = useState('');
  const [endDate, setEndDate] = useState('');
  const [customerId, setCustomerId] = useState('ALL');
  const [minTransactions, setMinTransactions] = useState(5);
  const [includeTest, setIncludeTest] = useState(false);
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(10);
  const [sortBy, setSortBy] = useState('');
  const [sortDir, setSortDir] = useState('desc');

  const [customers, setCustomers] = useState([]);
  const [report, setReport] = useState(null);
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    api.get('/admin/customers', { params: { page: 0, size: 100 } })
      .then((res) => setCustomers(res.data?.content || []))
      .catch(() => {});
  }, []);

  const loadReport = useCallback(async () => {
    setLoading(true);
    try {
      const res = await api.get(`/admin/reports/${reportType}`, {
        params: {
          startDate: startDate || undefined,
          endDate: endDate || undefined,
          customerId: customerId !== 'ALL' ? customerId : undefined,
          minTransactions: Math.max(0, Number(minTransactions) || 0),
          includeTest,
          page,
          size,
          sortBy: sortBy || undefined,
          sortDir,
        },
      });
      setReport(res.data);
    } catch (err) {
      notify('error', 'Report Query Failed', extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  }, [reportType, startDate, endDate, customerId, minTransactions, includeTest, page, size, sortBy, sortDir, notify]);

  useEffect(() => {
    loadReport();
  }, [loadReport]);

  const handleSort = (colKey) => {
    if (sortBy === colKey) {
      setSortDir((d) => (d === 'asc' ? 'desc' : 'asc'));
    } else {
      setSortBy(colKey);
      setSortDir('desc');
    }
    setPage(0);
  };

  const handleExportCsv = async () => {
    try {
      const token = getStoredSession()?.token || '';
      const params = new URLSearchParams();
      if (startDate) params.set('startDate', startDate);
      if (endDate) params.set('endDate', endDate);
      if (customerId !== 'ALL') params.set('customerId', customerId);
      params.set('minTransactions', String(Math.max(0, Number(minTransactions) || 0)));
      params.set('includeTest', String(includeTest));
      if (sortBy) params.set('sortBy', sortBy);
      params.set('sortDir', sortDir);

      const response = await fetch(`/api/admin/reports/${reportType}/export?${params.toString()}`, {
        headers: { Authorization: `Bearer ${token}` },
      });
      if (!response.ok) throw new Error('CSV export failed');
      const blob = await response.blob();
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `${reportType}-${new Date().toISOString().slice(0, 10)}.csv`;
      a.click();
      URL.revokeObjectURL(url);
      notify('success', 'CSV Exported', `${report?.title || reportType} downloaded.`);
    } catch (err) {
      notify('error', 'Export Failed', extractErrorMessage(err));
    }
  };

  const formatCell = (key, val) => {
    if (val === null || val === undefined || val === '') return '—';
    if (
      key.includes('balance') ||
      key.includes('amount') ||
      key.includes('volume') ||
      key.includes('flow')
    ) {
      const num = Number(val);
      if (!Number.isNaN(num)) {
        return `₹ ${num.toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
      }
    }
    if (key.includes('_at') || key === 'last_seen_at') {
      return formatDateTime(val);
    }
    if (key === 'status' || key === 'account_status' || key === 'transaction_status') {
      return <span className={`badge badge-${val}`}>{String(val)}</span>;
    }
    if (key === 'transaction_type' || key === 'account_type') {
      return <span className={`badge badge-${val}`}>{String(val)}</span>;
    }
    if (key === 'account_id' || key === 'transaction_id' || key === 'customer_id' || key === 'source_account_id' || key === 'destination_account_id') {
      return <span className="mono">{String(val)}</span>;
    }
    return String(val);
  };

  const summaryEntries = report?.summary ? Object.entries(report.summary) : [];

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 18 }}>
      <div className="panel">
        <div className="panel-header">
          <div>
            <h3 className="panel-title">Required SQL Reports (5 Reports)</h3>
            <p className="panel-subtitle">Parameterized SQL queries with joins, grouping, filtering, pagination, and CSV export</p>
          </div>
          <div className="toolbar">
            <button type="button" className="btn btn-secondary btn-sm" onClick={loadReport} disabled={loading}>
              <RefreshCw size={14} className={loading ? 'spinner' : ''} /> Run Query
            </button>
            <button type="button" className="btn btn-emerald btn-sm" onClick={handleExportCsv}>
              <Download size={14} /> Export CSV
            </button>
          </div>
        </div>

        {/* Report Selector & Filters */}
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(175px, 1fr))', gap: 12 }}>
          <div>
            <label className="field-label">Select SQL Report</label>
            <select
              className="select"
              value={reportType}
              onChange={(e) => {
                setReportType(e.target.value);
                setPage(0);
                setSortBy('');
              }}
            >
              {REPORT_TYPES.map((rt) => (
                <option key={rt.id} value={rt.id}>{rt.label}</option>
              ))}
            </select>
          </div>

          <div>
            <label className="field-label">Customer</label>
            <select
              className="select"
              value={customerId}
              onChange={(e) => {
                setCustomerId(e.target.value);
                setPage(0);
              }}
            >
              <option value="ALL">All Customers</option>
              {customers.map((c) => (
                <option key={c.customerId} value={c.customerId}>
                  {c.customerId} — {c.fullName}
                </option>
              ))}
            </select>
          </div>

          {reportType === 'accounts-over-n' && (
            <div>
              <label className="field-label">Min Transactions (N)</label>
              <input
                type="number"
                min="0"
                className="input tabular"
                value={minTransactions}
                onChange={(e) => {
                  setMinTransactions(e.target.value);
                  setPage(0);
                }}
              />
            </div>
          )}

          <div>
            <label className="field-label">Start Date</label>
            <input
              type="date"
              className="input"
              value={startDate}
              onChange={(e) => {
                setStartDate(e.target.value);
                setPage(0);
              }}
            />
          </div>

          <div>
            <label className="field-label">End Date</label>
            <input
              type="date"
              className="input"
              value={endDate}
              onChange={(e) => {
                setEndDate(e.target.value);
                setPage(0);
              }}
            />
          </div>

          <div>
            <label className="field-label">Rows per Page</label>
            <select
              className="select"
              value={size}
              onChange={(e) => {
                setSize(Number(e.target.value));
                setPage(0);
              }}
            >
              <option value={5}>5 rows</option>
              <option value={10}>10 rows</option>
              <option value={25}>25 rows</option>
            </select>
          </div>

          <div style={{ display: 'flex', alignItems: 'flex-end', gap: 8 }}>
            <label style={{ display: 'flex', alignItems: 'center', gap: 7, fontSize: '0.82rem', cursor: 'pointer', paddingBottom: 10 }}>
              <input
                type="checkbox"
                checked={includeTest}
                onChange={(e) => {
                  setIncludeTest(e.target.checked);
                  setPage(0);
                }}
              />
              Include 50k Benchmark Rows
            </label>
          </div>
        </div>
      </div>

      {/* Summary KPI Cards */}
      {summaryEntries.length > 0 && (
        <div className="kpi-grid">
          {summaryEntries.map(([k, v]) => (
            <div className="kpi-card" key={k}>
              <div className="kpi-top">
                <span>{k.replace(/([A-Z])/g, ' $1').trim()}</span>
                <FileSpreadsheet size={15} color="var(--accent-blue)" />
              </div>
              <div className="kpi-value tabular" style={{ fontSize: '1.3rem' }}>
                {typeof v === 'number' || (!Number.isNaN(Number(v)) && v !== '' && typeof v !== 'boolean')
                  ? k.toLowerCase().includes('volume') || k.toLowerCase().includes('amount') || k.toLowerCase().includes('flow')
                    ? `₹ ${Number(v).toLocaleString('en-IN', { minimumFractionDigits: 2 })}`
                    : Number(v).toLocaleString('en-IN')
                  : String(v ?? '0')}
              </div>
            </div>
          ))}
        </div>
      )}

      {/* Chart + Table */}
      <div className="grid-2" style={{ gridTemplateColumns: '1fr 2fr' }}>
        <div className="panel">
          <div className="panel-header">
            <div>
              <h3 className="panel-title">SQL Summary Chart</h3>
              <p className="panel-subtitle">Grouped SQL metrics</p>
            </div>
            <Filter size={16} color="var(--text-muted)" />
          </div>
          <SimpleBarChart
            data={report?.chartData || []}
            valueFormatter={(val) => Number(val).toLocaleString('en-IN')}
          />
        </div>

        <div className="panel">
          <div className="panel-header">
            <div>
              <h3 className="panel-title">{report?.title || 'SQL Report Results'}</h3>
              <p className="panel-subtitle">{report?.totalElements ?? 0} total rows matched</p>
            </div>
          </div>

          <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  {(report?.columns || []).map((col) => (
                    <th key={col.key} className="sortable" onClick={() => handleSort(col.key)}>
                      <span style={{ display: 'inline-flex', alignItems: 'center', gap: 5 }}>
                        {col.label}
                        <ArrowUpDown size={12} />
                      </span>
                    </th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {(report?.rows || []).map((row, idx) => (
                  <tr key={idx}>
                    {(report?.columns || []).map((col) => (
                      <td key={col.key}>{formatCell(col.key, row[col.key])}</td>
                    ))}
                  </tr>
                ))}
                {(!report?.rows || report.rows.length === 0) && (
                  <tr>
                    <td colSpan={report?.columns?.length || 1} style={{ textAlign: 'center', padding: 28, color: 'var(--text-muted)' }}>
                      {loading ? 'Executing SQL query...' : 'No records matched your filter criteria.'}
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>

          <div className="pagination">
            <span>
              Page {(report?.totalPages || 0) === 0 ? 0 : page + 1} of {report?.totalPages || 0} ({report?.totalElements || 0} rows)
            </span>
            <div className="toolbar">
              <button type="button" className="btn btn-secondary btn-sm" disabled={page <= 0} onClick={() => setPage((p) => p - 1)}>
                <ChevronLeft size={14} /> Prev
              </button>
              <button
                type="button"
                className="btn btn-secondary btn-sm"
                disabled={page + 1 >= (report?.totalPages || 0)}
                onClick={() => setPage((p) => p + 1)}
              >
                Next <ChevronRight size={14} />
              </button>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
