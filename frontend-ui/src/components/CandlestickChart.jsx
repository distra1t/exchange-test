import React, { useEffect, useMemo, useRef, useState } from 'react';
import { init, dispose } from 'klinecharts';

const TIMEFRAMES = [
  { label: '1s', ms: 1_000 },
  { label: '5s', ms: 5_000 },
  { label: '15s', ms: 15_000 },
  { label: '1m', ms: 60_000 },
  { label: '5m', ms: 300_000 },
];

function bucketTimestamp(tsMs, intervalMs) {
  return Math.floor(tsMs / intervalMs) * intervalMs;
}

function buildCandles(trades, intervalMs) {
  // trades expected newest-first; ensure ascending order for candle build
  const sorted = [...trades].sort((a, b) => new Date(a.timestamp) - new Date(b.timestamp));
  const byBucket = new Map();
  for (const t of sorted) {
    const tsMs = new Date(t.timestamp).getTime();
    const bucket = bucketTimestamp(tsMs, intervalMs);
    const price = Number(t.price);
    const qty = Number(t.quantity || 0);
    let c = byBucket.get(bucket);
    if (!c) {
      c = { time: bucket, open: price, high: price, low: price, close: price, volume: qty };
      byBucket.set(bucket, c);
    } else {
      c.high = Math.max(c.high, price);
      c.low = Math.min(c.low, price);
      c.close = price;
      c.volume += qty;
    }
  }
  return Array.from(byBucket.values()).sort((a, b) => a.time - b.time);
}

function computeSMA(values, period) {
  if (values.length === 0) return [];
  const out = new Array(values.length).fill(null);
  let sum = 0;
  for (let i = 0; i < values.length; i++) {
    sum += values[i];
    if (i >= period) sum -= values[i - period];
    if (i >= period - 1) out[i] = sum / period;
  }
  return out;
}

const CandlestickChart = ({ trades, height = 420 }) => {
  const [tf, setTf] = useState(TIMEFRAMES[3]); // default 1m
  const [lookback, setLookback] = useState(150); // number of candles

  const containerRef = useRef(null);
  const chartRef = useRef(null);
  const visibleRangeRef = useRef(null);

  const candles = useMemo(() => buildCandles(trades, tf.ms), [trades, tf]);
  const sliced = useMemo(() => candles.slice(-lookback), [candles, lookback]);
  const klineData = useMemo(() => sliced.map(c => ({
    timestamp: c.time, // ms
    open: c.open,
    high: c.high,
    low: c.low,
    close: c.close,
    volume: c.volume,
  })), [sliced]);

  // Initialize KLineCharts with a separate volume pane
  useEffect(() => {
    const el = containerRef.current;
    if (!el) return;

    const chart = init(el, {
      styles: {
        grid: {
          horizontal: { color: '#1f2533' },
          vertical: { color: '#1f2533' },
        },
        candle: {
          type: 'candle_solid',
          upColor: '#22c55e',
          downColor: '#ef4444',
          priceMark: { last: { upColor: '#22c55e', downColor: '#ef4444' } },
        },
        xAxis: { line: { color: '#2a3244' }, tickText: { color: '#9aa4b2' } },
        yAxis: { line: { color: '#2a3244' }, tickText: { color: '#9aa4b2' } },
      },
    });
    chartRef.current = chart;

    // Create volume indicator in a separate pane
    chart.createIndicator('VOL', false, { height: Math.max(80, Math.round(height * 0.28)) });

    // Resize observer to keep chart fitting container
    const ro = new ResizeObserver(() => {
      const rect = el.getBoundingClientRect();
      chart.resize(rect.width, rect.height);
    });
    ro.observe(el);

    return () => {
      ro.disconnect();
      const id = el && el.getAttribute('id');
      try { dispose(id || el); } catch (e) { /* ignore */ }
    };
  }, [height]);

  // Update series data when candles/timeframe change
  // Apply data while preserving visible range
  useEffect(() => {
    if (!chartRef.current) return;
    const chart = chartRef.current;

    // Save current range before applying new data
    try {
      visibleRangeRef.current = chart.getVisibleRange();
    } catch (_) {
      // ignore
    }

    chart.applyNewData(klineData);

    // Restore user's zoom/pan if available
    if (visibleRangeRef.current) {
      try { chart.setVisibleRange(visibleRangeRef.current); } catch (_) { /* ignore */ }
    }
  }, [klineData]);

  return (
    <div className="panel full-span">
      <div className="panel-header">
        <h2>Candlestick Chart</h2>
      </div>
      <div className="panel-body">
        <div className="chart-controls" role="toolbar" aria-label="chart-controls">
          <div className="timeframes">
            {TIMEFRAMES.map(opt => (
              <button
                key={opt.label}
                type="button"
                className={`tf-btn ${tf.label === opt.label ? 'active' : ''}`}
                onClick={() => setTf(opt)}
              >{opt.label}</button>
            ))}
          </div>
          <div className="lookback">
            <label>Bars: </label>
            <input type="range" min="50" max="400" step="10" value={lookback} onChange={e => setLookback(Number(e.target.value))} />
            <span>{lookback}</span>
          </div>
        </div>

        <div ref={containerRef} className="candles-canvas-wrap" style={{ height }} />
      </div>
    </div>
  );
};

export default CandlestickChart;


