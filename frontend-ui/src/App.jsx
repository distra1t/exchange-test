import { useState, useEffect, useMemo } from 'react';
import OrderBook from './components/OrderBook';
import TradesFeed from './components/TradesFeed';
import TradePanel from './components/TradePanel';
import CandlestickChart from './components/CandlestickChart';

function App() {
  const [orderBook, setOrderBook] = useState({ bids: [], asks: [] });
  const [trades, setTrades] = useState([]);

  useEffect(() => {
    // Note: Use 'ws' not 'http'. The port is your Spring Boot app's port.
    const ws = new WebSocket('ws://localhost:8080/marketdata');

    ws.onopen = () => {
      console.log('Connected to WebSocket');
    };

    ws.onmessage = (event) => {
      const message = JSON.parse(event.data);
      
      // We check the 'type' field we added in the backend
      if (message.type === 'orderbook') {
        setOrderBook(message.data);
      } else if (message.type === 'trade') {
        // Add new trade to the beginning of the list, and keep only the last 500 for chart depth
        setTrades(prevTrades => [message.data, ...prevTrades.slice(0, 499)]);
      }
    };

    ws.onclose = () => {
      console.log('Disconnected from WebSocket');
    };

    ws.onerror = (error) => {
      console.error('WebSocket Error:', error);
    };

    // Cleanup function: close the connection when the component unmounts
    return () => {
      ws.close();
    };
  }, []); // The empty dependency array [] means this effect runs once on mount

  const bestBid = useMemo(() => {
    if (!orderBook.bids || orderBook.bids.length === 0) return null;
    // bids array expected highest first
    return parseFloat(orderBook.bids[0].price);
  }, [orderBook.bids]);

  const bestAsk = useMemo(() => {
    if (!orderBook.asks || orderBook.asks.length === 0) return null;
    // asks array expected lowest first
    return parseFloat(orderBook.asks[0].price);
  }, [orderBook.asks]);

  const lastTrade = trades.length > 0 ? trades[0] : null;

  return (
    <div className="page-shell">
      <header className="app-header">
        <div className="brand">Crypto Exchange</div>
        <div className="ticker" aria-label="market-ticker">
          <div className="pair">BTC-USD</div>
          <div className="stats">
            <span className="stat">Bid: <span className="value buy">{bestBid != null ? bestBid.toFixed(2) : '--'}</span></span>
            <span className="stat">Ask: <span className="value sell">{bestAsk != null ? bestAsk.toFixed(2) : '--'}</span></span>
            {lastTrade && (
              <span className="stat">Last: <span className={`value ${lastTrade.side === 'BUY' ? 'buy' : 'sell'}`}>{Number(lastTrade.price).toFixed(2)}</span></span>
            )}
          </div>
        </div>
      </header>

      <main className="app-container">
        <div className="grid-span-3">
          <CandlestickChart trades={trades} />
        </div>
        <OrderBook bids={orderBook.bids} asks={orderBook.asks} />
        <TradesFeed trades={trades} />
        <TradePanel bestBid={bestBid} bestAsk={bestAsk} lastTrade={lastTrade} />
      </main>
    </div>
  );

}

export default App;