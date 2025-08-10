import { useState, useEffect } from 'react';
import OrderBook from './components/OrderBook';
import TradesFeed from './components/TradesFeed';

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
        // Add new trade to the beginning of the list, and keep only the last 20
        setTrades(prevTrades => [message.data, ...prevTrades.slice(0, 19)]);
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

  return (
    <>
      <h1>Crypto Exchange</h1>
      <div className="app-container">
        <OrderBook bids={orderBook.bids} asks={orderBook.asks} />
        <TradesFeed trades={trades} />
      </div>
    </>
  );

}

export default App;