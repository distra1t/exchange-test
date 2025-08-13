import React from 'react';

const OrderBook = ({ bids, asks }) => {

  // 1. Find the maximum total quantity to set the scale for the bars.
  // We look across both bids and asks to find the single largest quantity.
  const allQuantities = [
    ...bids.map(level => parseFloat(level.quantity)),
    ...asks.map(level => parseFloat(level.quantity))
  ];
  // We add '1' to prevent division by zero if the book is empty.
  const maxQuantity = Math.max(...allQuantities, 1);

  // 2. Updated render function now includes the bar visualization.
  const renderLevels = (levels, isBids) => {
    const sortedLevels = isBids ? levels : [...levels].reverse();

    return sortedLevels.map((level, index) => {
      const quantity = parseFloat(level.quantity);
      // Calculate the width of the bar as a percentage of the max quantity.
      const barWidth = (quantity / maxQuantity) * 100;

      return (
        <tr key={index}>
          <td className="price">{parseFloat(level.price).toFixed(2)}</td>
          {/* This cell now contains the bar and the text */}
          <td className="quantity-cell">
            <div
              className="quantity-bar"
              style={{ width: `${barWidth}%` }}
            ></div>
            <span className="quantity-text">
              {quantity.toFixed(4)}
            </span>
          </td>
        </tr>
      );
    });
  };

  return (
    <div className="order-book-container panel">
      <div className="panel-header">
        <h2>Order Book</h2>
      </div>
      <div className="panel-body scrollable">
        <div className="ob-tables">
          <table className="bids">
            <thead>
              <tr>
                <th>Price (USD)</th>
                <th>Quantity</th>
              </tr>
            </thead>
            <tbody>
              {renderLevels(bids, true)}
            </tbody>
          </table>
          <table className="asks">
            <thead>
              <tr>
                <th>Price (USD)</th>
                <th>Quantity</th>
              </tr>
            </thead>
            <tbody>
              {renderLevels(asks, false)}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
};

export default OrderBook;