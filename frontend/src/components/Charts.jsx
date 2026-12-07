const PALETTE = ['#3b82f6', '#10b981', '#f59e0b', '#6366f1', '#f43f5e', '#06b6d4', '#8b5cf6'];

export function SimpleBarChart({ data = [], height = 210, valueFormatter = (v) => v }) {
  if (!data || data.length === 0) {
    return (
      <div style={{ height, display: 'flex', alignItems: 'center', justifyContent: 'center', color: 'var(--text-muted)', fontSize: '0.84rem' }}>
        No chart data available
      </div>
    );
  }

  const maxVal = Math.max(1, ...data.map((d) => Number(d.value || 0)));

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 10, minHeight: height, justifyContent: 'center' }}>
      {data.slice(0, 8).map((item, idx) => {
        const val = Number(item.value || 0);
        const pct = Math.max(2, Math.round((val / maxVal) * 100));
        const color = PALETTE[idx % PALETTE.length];
        return (
          <div key={`${item.label}-${idx}`} style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.78rem', fontWeight: 600 }}>
              <span style={{ color: 'var(--text-main)', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap', maxWidth: '65%' }}>
                {String(item.label || 'N/A')}
              </span>
              <span className="tabular" style={{ color: 'var(--text-sub)' }}>
                {valueFormatter(val)}
              </span>
            </div>
            <div style={{ height: 9, borderRadius: 999, background: 'var(--bg-subcard)', border: '1px solid var(--border)', overflow: 'hidden' }}>
              <div style={{ width: `${pct}%`, height: '100%', background: color, borderRadius: 999, transition: 'width 0.35s ease' }} />
            </div>
          </div>
        );
      })}
    </div>
  );
}

export function LivePerformanceChart({ points = [], metric = 'tps', color = '#3b82f6', unit = 'tx/s' }) {
  const width = 560;
  const height = 190;
  const padL = 48;
  const padR = 16;
  const padT = 16;
  const padB = 28;

  if (!points || points.length === 0) {
    return (
      <div style={{ height, display: 'flex', alignItems: 'center', justifyContent: 'center', color: 'var(--text-muted)', fontSize: '0.84rem' }}>
        Start the 50,000 transaction test to stream real-time telemetry
      </div>
    );
  }

  const vals = points.map((p) => Number(p[metric] || 0));
  const maxVal = Math.max(1, ...vals) * 1.1;
  const minVal = 0;

  const plotW = width - padL - padR;
  const plotH = height - padT - padB;

  const coords = points.map((p, idx) => {
    const x = padL + (points.length === 1 ? plotW / 2 : (idx / (points.length - 1)) * plotW);
    const y = padT + plotH - ((Number(p[metric] || 0) - minVal) / (maxVal - minVal)) * plotH;
    return { x, y, p };
  });

  const linePath = coords.map((c, i) => `${i === 0 ? 'M' : 'L'}${c.x.toFixed(1)},${c.y.toFixed(1)}`).join(' ');
  const areaPath = `${linePath} L${coords[coords.length - 1].x.toFixed(1)},${(padT + plotH).toFixed(1)} L${coords[0].x.toFixed(1)},${(padT + plotH).toFixed(1)} Z`;

  return (
    <svg viewBox={`0 0 ${width} ${height}`} style={{ width: '100%', height: 'auto', display: 'block' }}>
      <defs>
        <linearGradient id={`grad-${metric}`} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stopColor={color} stopOpacity="0.35" />
          <stop offset="100%" stopColor={color} stopOpacity="0.02" />
        </linearGradient>
      </defs>
      {[0, 0.5, 1].map((ratio) => {
        const y = padT + plotH * (1 - ratio);
        const labelVal = Math.round(maxVal * ratio);
        return (
          <g key={ratio}>
            <line x1={padL} y1={y} x2={width - padR} y2={y} stroke="var(--border)" strokeDasharray="3 3" />
            <text x={padL - 8} y={y + 4} textAnchor="end" fill="var(--text-muted)" fontSize="10">
              {labelVal}
            </text>
          </g>
        );
      })}
      <path d={areaPath} fill={`url(#grad-${metric})`} />
      <path d={linePath} fill="none" stroke={color} strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round" />
      {coords.length > 0 && (
        <circle
          cx={coords[coords.length - 1].x}
          cy={coords[coords.length - 1].y}
          r="4.5"
          fill={color}
          stroke="#ffffff"
          strokeWidth="1.5"
        />
      )}
      <text x={padL} y={height - 6} fill="var(--text-muted)" fontSize="10">
        0s
      </text>
      <text x={width - padR} y={height - 6} textAnchor="end" fill="var(--text-muted)" fontSize="10">
        {points[points.length - 1].elapsedSec}s ({Number(points[points.length - 1][metric] || 0).toFixed(1)} {unit})
      </text>
    </svg>
  );
}

export function DonutBreakdown({ segments = [], centerLabel = 'Total', centerValue = '0' }) {
  const total = segments.reduce((acc, s) => acc + Number(s.value || 0), 0);
  const r = 46;
  const circ = 2 * Math.PI * r;
  const computedSegments = segments.reduce((acc, seg) => {
    const val = Number(seg.value || 0);
    const dash = total > 0 ? (val / total) * circ : 0;
    const prevOffset = acc.length > 0 ? acc[acc.length - 1].nextOffset : 0;
    acc.push({ ...seg, dash, offset: prevOffset, nextOffset: prevOffset + dash });
    return acc;
  }, []);

  return (
    <div style={{ display: 'flex', alignItems: 'center', gap: 20, flexWrap: 'wrap' }}>
      <svg width="128" height="128" viewBox="0 0 128 128">
        <circle cx="64" cy="64" r={r} fill="none" stroke="var(--bg-subcard)" strokeWidth="14" />
        {total > 0 &&
          computedSegments.map((seg, i) => (
            <circle
              key={i}
              cx="64"
              cy="64"
              r={r}
              fill="none"
              stroke={seg.color || PALETTE[i % PALETTE.length]}
              strokeWidth="14"
              strokeDasharray={`${seg.dash} ${circ - seg.dash}`}
              strokeDashoffset={-seg.offset}
              transform="rotate(-90 64 64)"
            />
          ))}
        <text x="64" y="59" textAnchor="middle" fill="var(--text-sub)" fontSize="10" fontWeight="600">
          {centerLabel}
        </text>
        <text x="64" y="76" textAnchor="middle" fill="var(--text-main)" fontSize="16" fontWeight="800">
          {centerValue}
        </text>
      </svg>

      <div style={{ display: 'flex', flexDirection: 'column', gap: 8, flex: 1, minWidth: 140 }}>
        {segments.map((seg, i) => (
          <div key={i} style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', fontSize: '0.82rem' }}>
            <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
              <span style={{ width: 10, height: 10, borderRadius: 3, background: seg.color || PALETTE[i % PALETTE.length], display: 'inline-block' }} />
              <span style={{ color: 'var(--text-sub)', fontWeight: 600 }}>{seg.label}</span>
            </div>
            <strong className="tabular">{Number(seg.value || 0).toLocaleString('en-IN')}</strong>
          </div>
        ))}
      </div>
    </div>
  );
}
