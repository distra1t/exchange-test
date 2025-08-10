package com.exchange.api_gateway.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.exchange.api_gateway.model.OrderBookSnapshot;
import com.exchange.api_gateway.model.Trade;

@Profile("sim")
@Service
public class MarketSimulatorService {

    private final MarketDataHandler marketDataHandler;

    // Use TreeMap for sorted keys (prices). A NavigableMap is very powerful.
    private final NavigableMap<BigDecimal, BigDecimal> bids = new TreeMap<>(Collections.reverseOrder());
    private final NavigableMap<BigDecimal, BigDecimal> asks = new TreeMap<>();
    private BigDecimal lastTradePrice = new BigDecimal("45000.00");

    public MarketSimulatorService(MarketDataHandler marketDataHandler) {
        this.marketDataHandler = marketDataHandler;
        initializeOrderBook();
    }

    private void initializeOrderBook() {
        for (int i = 0; i < 10; i++) {
            bids.put(lastTradePrice.subtract(new BigDecimal(i + 1)), randomQuantity());
            asks.put(lastTradePrice.add(new BigDecimal(i + 1)), randomQuantity());
        }
    }
    
    // This method runs every 1.5 seconds
    @Scheduled(fixedRate = 1500)
    public void simulateMarketActivity() {
        if (Math.random() > 0.3) { // 70% chance of a trade
            executeTrade();
        } else { // 30% chance of a maker order
            addMakerOrder();
        }

        broadcastOrderBook();
    }

    private void executeTrade() {
        if (asks.isEmpty() || bids.isEmpty()) return;

        boolean isBuy = Math.random() > 0.5;
        BigDecimal price;
        BigDecimal quantity = randomQuantity().divide(new BigDecimal(2), RoundingMode.HALF_UP);

        if (isBuy) {
            price = asks.firstKey(); // A buy crosses the spread and hits the best ask
            updateLevel(asks, price, quantity.negate());
        } else {
            price = bids.firstKey(); // A sell hits the best bid
            updateLevel(bids, price, quantity.negate());
        }
        
        lastTradePrice = price;
        Trade trade = new Trade(isBuy ? "BUY" : "SELL", price, quantity, Instant.now());
        marketDataHandler.broadcast(Map.of("type", "trade", "data", trade));
    }

    private void addMakerOrder() {
        boolean isBuy = Math.random() > 0.5;
        BigDecimal priceStep = new BigDecimal(Math.random() * 5).setScale(2, RoundingMode.HALF_UP);
        BigDecimal price;

        if (isBuy) {
            price = bids.isEmpty() ? lastTradePrice.subtract(priceStep) : bids.firstKey().subtract(priceStep);
        } else {
            price = asks.isEmpty() ? lastTradePrice.add(priceStep) : asks.firstKey().add(priceStep);
        }
        updateLevel(isBuy ? bids : asks, price, randomQuantity());
    }

    private void updateLevel(NavigableMap<BigDecimal, BigDecimal> bookSide, BigDecimal price, BigDecimal quantity) {
        bookSide.merge(price, quantity, BigDecimal::add);
        if (bookSide.get(price).compareTo(BigDecimal.ZERO) <= 0) {
            bookSide.remove(price);
        }
    }

    private void broadcastOrderBook() {
        List<OrderBookSnapshot.Level> bidLevels = bids.entrySet().stream()
                .limit(15).map(entry -> new OrderBookSnapshot.Level(entry.getKey(), entry.getValue()))
                .toList();
        List<OrderBookSnapshot.Level> askLevels = asks.entrySet().stream()
                .limit(15).map(entry -> new OrderBookSnapshot.Level(entry.getKey(), entry.getValue()))
                .toList();

        OrderBookSnapshot snapshot = new OrderBookSnapshot(bidLevels, askLevels);
        marketDataHandler.broadcast(Map.of("type", "orderbook", "data", snapshot));
    }
    
    private BigDecimal randomQuantity() {
        return BigDecimal.valueOf(Math.random() * 5).setScale(4, RoundingMode.HALF_UP);
    }
}