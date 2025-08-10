package com.exchange.api_gateway.service;

import com.exchange.api_gateway.model.OrderBookSnapshot;
import com.exchange.api_gateway.model.Trade;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.concurrent.*;

@Profile("engine")
@Service
public class EngineGatewayService {

    private final MarketDataHandler marketDataHandler;
    private final ExecutorService mainExecutor = Executors.newSingleThreadExecutor();
    private final ScheduledExecutorService snapshotScheduler = Executors.newSingleThreadScheduledExecutor();

    // In-memory representation of the order book state (thread-safe)
    private final NavigableMap<BigDecimal, BigDecimal> bids =
            new ConcurrentSkipListMap<>(Collections.reverseOrder());
    private final NavigableMap<BigDecimal, BigDecimal> asks =
            new ConcurrentSkipListMap<>();

    private Socket clientSocket;
    private OutputStream out;
    private InputStream in;

    // Fixed-point scaling factor (must match C++)
    private static final long SCALE_FACTOR = 100L;

    public EngineGatewayService(MarketDataHandler marketDataHandler) {
        this.marketDataHandler = marketDataHandler;
    }

    @PostConstruct
    private void start() {
        mainExecutor.submit(this::run);
        // Schedule the task to broadcast order book snapshots 10 times per second
        snapshotScheduler.scheduleAtFixedRate(this::broadcastOrderBook, 100, 100, TimeUnit.MILLISECONDS);
    }

    @PreDestroy
    private void stop() {
        try {
            mainExecutor.shutdownNow();
            snapshotScheduler.shutdownNow();
            if (clientSocket != null) clientSocket.close();
        } catch (IOException e) {
            System.err.println("Error closing socket: " + e.getMessage());
        }
    }

    private void run() {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                System.out.println("Connecting to C++ matching engine...");
                clientSocket = new Socket("localhost", 9090);
                out = clientSocket.getOutputStream();
                in = clientSocket.getInputStream();
                System.out.println("Connected to C++ matching engine.");

                // Main listening loop
                while (clientSocket.isConnected()) {
                    // EngineEvent size is 18 bytes (1 for type, 17 for largest union member)
                    byte[] eventBytes = in.readNBytes(18);
                    if (eventBytes.length == 0) break; // Stream closed
                    processEngineEvent(eventBytes);
                }

            } catch (IOException e) {
                System.err.println("Connection to engine failed or lost: " + e.getMessage());
            } finally {
                closeConnection();
                try {
                    // Wait 3 seconds before trying to reconnect
                    Thread.sleep(3000);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt(); // Preserve interrupt status
                }
            }
        }
    }

    private void closeConnection() {
        try {
            if (in != null) in.close();
            if (out != null) out.close();
            if (clientSocket != null) clientSocket.close();
        } catch (IOException e) {
            // Ignore
        }
        System.out.println("Connection closed.");
    }
    
    // The public API for our service
    public void sendNewOrderCommand(BigDecimal price, BigDecimal quantity, String side) throws IOException {
        // Command struct size is 22 bytes
        ByteBuffer buffer = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN);
        buffer.put((byte) 1); // CommandType::NewOrder = 1
        buffer.putInt(0); // order_id is not used for new orders
        buffer.put((byte) (side.equalsIgnoreCase("BUY") ? 0 : 1));
        buffer.putLong(price.multiply(BigDecimal.valueOf(SCALE_FACTOR)).longValue());
        buffer.putLong(quantity.multiply(BigDecimal.valueOf(SCALE_FACTOR)).longValue());

        if (out != null) {
            out.write(buffer.array());
            out.flush();
        }
    }

    private void processEngineEvent(byte[] eventBytes) {
        ByteBuffer buffer = ByteBuffer.wrap(eventBytes).order(ByteOrder.LITTLE_ENDIAN);
        byte eventType = buffer.get();

        if (eventType == 1) { // Trade Event
            long priceLong = buffer.getLong();
            long qtyLong = buffer.getLong();
            byte sideByte = buffer.get();
            BigDecimal price = BigDecimal.valueOf(priceLong).divide(BigDecimal.valueOf(SCALE_FACTOR));
            BigDecimal quantity = BigDecimal.valueOf(qtyLong).divide(BigDecimal.valueOf(SCALE_FACTOR));

            String side = (sideByte == 0) ? "BUY" : "SELL";
            Trade trade = new Trade(side, price, quantity, Instant.now());
            marketDataHandler.broadcast(Map.of("type", "trade", "data", trade));

        } else if (eventType == 2) { // OrderBookUpdate Event
            long priceLong = buffer.getLong();
            long qtyLong = buffer.getLong();
            byte sideByte = buffer.get();

            BigDecimal price = BigDecimal.valueOf(priceLong, 2);
            BigDecimal quantity = BigDecimal.valueOf(qtyLong, 2);

            NavigableMap<BigDecimal, BigDecimal> bookSide = (sideByte == 0) ? bids : asks;
            if (quantity.compareTo(BigDecimal.ZERO) == 0) {
                bookSide.remove(price);
            } else {
                bookSide.put(price, quantity);
            }
        }
    }
    
    private void broadcastOrderBook() {
        // This is the throttled update to the UI
        List<OrderBookSnapshot.Level> bidLevels;
        List<OrderBookSnapshot.Level> askLevels;

        bidLevels = bids.entrySet().stream()
                .limit(15).map(entry -> new OrderBookSnapshot.Level(entry.getKey(), entry.getValue()))
                .toList();
        askLevels = asks.entrySet().stream()
                .limit(15).map(entry -> new OrderBookSnapshot.Level(entry.getKey(), entry.getValue()))
                .toList();

        OrderBookSnapshot snapshot = new OrderBookSnapshot(bidLevels, askLevels);
        marketDataHandler.broadcast(Map.of("type", "orderbook", "data", snapshot));
    }
}