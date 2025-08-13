import React, { useMemo, useState } from 'react';

const clampToTwoDecimals = (value) => {
  const num = Number(value);
  if (Number.isNaN(num)) return '';
  return Math.round(num * 100) / 100;
};

const TradePanel = ({ bestBid, bestAsk, lastTrade }) => {
  const [type, setType] = useState('LIMIT');
  const [side, setSide] = useState('BUY');
  const [price, setPrice] = useState('');
  const [quantity, setQuantity] = useState('');
  const [stopPrice, setStopPrice] = useState('');
  const [twapDurationSec, setTwapDurationSec] = useState('');
  const [twapSlices, setTwapSlices] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [status, setStatus] = useState(null); // { type: 'success' | 'error', message: string }

  const canSubmit = useMemo(() => {
    const q = Number(quantity);
    if (q <= 0 || submitting) return false;
    if (type === 'MARKET') return true;
    if (type === 'LIMIT') return Number(price) > 0;
    if (type === 'STOP_MARKET') return Number(stopPrice) > 0;
    if (type === 'STOP_LIMIT') return Number(stopPrice) > 0 && Number(price) > 0;
    if (type === 'TWAP_MARKET') return Number(twapDurationSec) > 0 && Number(twapSlices) > 0;
    if (type === 'TWAP_LIMIT') return Number(twapDurationSec) > 0 && Number(twapSlices) > 0 && Number(price) > 0;
    return false;
  }, [price, quantity, stopPrice, twapDurationSec, twapSlices, submitting, type]);

  const quickFill = (what) => {
    if (type === 'MARKET' || type === 'STOP_MARKET' || type === 'TWAP_MARKET') return;
    if (what === 'bid' && bestBid != null) setPrice(String(clampToTwoDecimals(bestBid)));
    if (what === 'ask' && bestAsk != null) setPrice(String(clampToTwoDecimals(bestAsk)));
    if (what === 'last' && lastTrade?.price != null) setPrice(String(clampToTwoDecimals(lastTrade.price)));
  };

  const submitOrder = async () => {
    setStatus(null);
    const roundedQty = clampToTwoDecimals(quantity);
    const body = { type, side, quantity: roundedQty };

    if (type === 'LIMIT' || type === 'TWAP_LIMIT') {
      const roundedPrice = clampToTwoDecimals(price);
      if (!roundedPrice || !roundedQty) return;
      body.price = roundedPrice;
    }
    if (type === 'STOP_MARKET' || type === 'STOP_LIMIT') {
      const roundedStop = clampToTwoDecimals(stopPrice);
      if (!roundedStop || !roundedQty) return;
      body.stopPrice = roundedStop;
      if (type === 'STOP_LIMIT') body.limitPrice = clampToTwoDecimals(price);
    }
    if (type === 'TWAP_MARKET' || type === 'TWAP_LIMIT') {
      const d = Number(twapDurationSec);
      const s = Number(twapSlices);
      if (!d || !s) return;
      body.twapDurationSec = d;
      body.twapSlices = s;
    }

    try {
      setSubmitting(true);
      const res = await fetch('http://localhost:8080/api/orders', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body)
      });

      const data = await res.json().catch(() => ({}));
      if (!res.ok) throw new Error(data.error || 'Order rejected');

      setStatus({ type: 'success', message: 'Order submitted' });
      setQuantity('');
      setPrice('');
      setStopPrice('');
      setTwapDurationSec('');
      setTwapSlices('');
    } catch (err) {
      setStatus({ type: 'error', message: err.message || 'Failed to submit' });
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <section className="trade-panel panel">
      <div className="panel-header">
        <h2>Place Order</h2>
      </div>

      <div className="panel-body">
        <div className="order-type-toggle" role="tablist" aria-label="order-type">
          <button
            type="button"
            className={`type-btn ${type === 'LIMIT' ? 'active' : ''}`}
            onClick={() => setType('LIMIT')}
            disabled={submitting}
            aria-pressed={type === 'LIMIT'}
          >
            Limit
          </button>
          <button
            type="button"
            className={`type-btn ${type === 'MARKET' ? 'active' : ''}`}
            onClick={() => setType('MARKET')}
            disabled={submitting}
            aria-pressed={type === 'MARKET'}
          >
            Market
          </button>
          <button
            type="button"
            className={`type-btn ${type === 'STOP_MARKET' ? 'active' : ''}`}
            onClick={() => setType('STOP_MARKET')}
            disabled={submitting}
            aria-pressed={type === 'STOP_MARKET'}
          >
            Stop Market
          </button>
          <button
            type="button"
            className={`type-btn ${type === 'STOP_LIMIT' ? 'active' : ''}`}
            onClick={() => setType('STOP_LIMIT')}
            disabled={submitting}
            aria-pressed={type === 'STOP_LIMIT'}
          >
            Stop Limit
          </button>
          <button
            type="button"
            className={`type-btn ${type === 'TWAP_MARKET' ? 'active' : ''}`}
            onClick={() => setType('TWAP_MARKET')}
            disabled={submitting}
            aria-pressed={type === 'TWAP_MARKET'}
          >
            TWAP Market
          </button>
          <button
            type="button"
            className={`type-btn ${type === 'TWAP_LIMIT' ? 'active' : ''}`}
            onClick={() => setType('TWAP_LIMIT')}
            disabled={submitting}
            aria-pressed={type === 'TWAP_LIMIT'}
          >
            TWAP Limit
          </button>
        </div>

        <div className="side-toggle">
          <button
            type="button"
            className={`side-btn ${side === 'BUY' ? 'active buy' : 'buy'}`}
            onClick={() => setSide('BUY')}
            disabled={submitting}
            aria-pressed={side === 'BUY'}
          >
            BUY
          </button>
          <button
            type="button"
            className={`side-btn ${side === 'SELL' ? 'active sell' : 'sell'}`}
            onClick={() => setSide('SELL')}
            disabled={submitting}
            aria-pressed={side === 'SELL'}
          >
            SELL
          </button>
        </div>

        {(type === 'LIMIT' || type === 'TWAP_LIMIT' || type === 'STOP_LIMIT') && (
          <div className="form-row">
            <label>Price (USD)</label>
            <input
              type="number"
              min="0"
              step="0.01"
              value={price}
              onChange={(e) => setPrice(e.target.value)}
              placeholder="0.00"
              disabled={submitting}
            />
            <div className="quick-fill">
              <button type="button" onClick={() => quickFill('bid')} disabled={bestBid == null || submitting}>Best Bid</button>
              <button type="button" onClick={() => quickFill('ask')} disabled={bestAsk == null || submitting}>Best Ask</button>
              <button type="button" onClick={() => quickFill('last')} disabled={!lastTrade || submitting}>Last</button>
            </div>
          </div>
        )}

        {(type === 'STOP_MARKET' || type === 'STOP_LIMIT') && (
          <div className="form-row">
            <label>Stop Price</label>
            <input
              type="number"
              min="0"
              step="0.01"
              value={stopPrice}
              onChange={(e) => setStopPrice(e.target.value)}
              placeholder="0.00"
              disabled={submitting}
            />
          </div>
        )}

        {(type === 'TWAP_MARKET' || type === 'TWAP_LIMIT') && (
          <div className="form-row twap-params">
            <label>TWAP Duration (sec)</label>
            <input
              type="number"
              min="1"
              step="1"
              value={twapDurationSec}
              onChange={(e) => setTwapDurationSec(e.target.value)}
              placeholder="e.g. 30"
              disabled={submitting}
            />
            <label>Slices</label>
            <input
              type="number"
              min="1"
              step="1"
              value={twapSlices}
              onChange={(e) => setTwapSlices(e.target.value)}
              placeholder="e.g. 5"
              disabled={submitting}
            />
          </div>
        )}

        <div className="form-row">
          <label>Quantity</label>
          <input
            type="number"
            min="0"
            step="0.01"
            value={quantity}
            onChange={(e) => setQuantity(e.target.value)}
            placeholder="0.00"
            disabled={submitting}
          />
        </div>

        <button
          type="button"
          className={`submit-btn ${side === 'BUY' ? 'buy' : 'sell'}`}
          onClick={submitOrder}
          disabled={!canSubmit}
        >
          {submitting ? 'Submitting…' : `${side} ${type}`}
        </button>

        {status && (
          <div className={`status ${status.type}`}>{status.message}</div>
        )}

        <div className="market-hints">
          {bestBid != null && <div>Best Bid: <span className="hint buy">{Number(bestBid).toFixed(2)}</span></div>}
          {bestAsk != null && <div>Best Ask: <span className="hint sell">{Number(bestAsk).toFixed(2)}</span></div>}
          {lastTrade?.price != null && (
            <div>Last: <span className={`hint ${lastTrade.side === 'BUY' ? 'buy' : 'sell'}`}>
              {Number(lastTrade.price).toFixed(2)} ({lastTrade.side})
            </span></div>
          )}
        </div>
      </div>
    </section>
  );
};

export default TradePanel; 