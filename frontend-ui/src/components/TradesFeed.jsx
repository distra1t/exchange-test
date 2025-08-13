import React from 'react';

const TradesFeed = ({ trades }) => {
  return (
    <div className="trades-feed-container panel">
      <div className="panel-header">
        <h2>Trades Feed</h2>
      </div>
      <div className="panel-body scrollable">
        <table className="compact">
          <thead>
            <tr>
              <th>Side</th>
              <th>Price</th>
              <th>Quantity</th>
              <th>Time</th>
            </tr>
          </thead>
          <tbody>
            {trades.map((trade, index) => {
              const date = new Date(trade.timestamp);
              const timeStr = date.toLocaleTimeString(undefined, { hour: '2-digit', minute: '2-digit', second: '2-digit' });
              return (
                <tr key={`${trade.timestamp}-${index}`} className={trade.side === 'BUY' ? 'trade-buy' : 'trade-sell'}>
                  <td>{trade.side}</td>
                  <td>{parseFloat(trade.price).toFixed(2)}</td>
                  <td>{parseFloat(trade.quantity).toFixed(4)}</td>
                  <td>{timeStr}</td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
    </div>
  );
};

export default TradesFeed;