import React from 'react';

const TradesFeed = ({ trades }) => {
  return (
    <div className="trades-feed-container">
      <h2>Trades Feed</h2>
      <table>
        <thead>
          <tr>
            <th>Side</th>
            <th>Price</th>
            <th>Quantity</th>
            <th>Time</th>
          </tr>
        </thead>
        <tbody>
          {trades.map((trade, index) => (
            <tr key={index} className={trade.side === 'BUY' ? 'trade-buy' : 'trade-sell'}>
              <td>{trade.side}</td>
              <td>{parseFloat(trade.price).toFixed(2)}</td>
              <td>{parseFloat(trade.quantity).toFixed(4)}</td>
              <td>{new Date(trade.timestamp).toLocaleTimeString()}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
};

export default TradesFeed;