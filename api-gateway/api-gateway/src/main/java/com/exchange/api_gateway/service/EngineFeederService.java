package com.exchange.api_gateway.service;

import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.concurrent.ThreadLocalRandom;

@Profile("engine")
@Service
public class EngineFeederService {

    private final EngineGatewayService engineGatewayService;

    public EngineFeederService(EngineGatewayService engineGatewayService) {
        this.engineGatewayService = engineGatewayService;
    }

    // Send a small randomized order every 200ms to exercise the C++ engine
    @Scheduled(fixedRate = 200)
    public void feedOrders() {
        try {
            String side = ThreadLocalRandom.current().nextBoolean() ? "BUY" : "SELL";

            // Keep prices within 0..999.99 since the engine preallocates 100000 levels
            BigDecimal base = new BigDecimal("500.00");
            BigDecimal delta = BigDecimal.valueOf(ThreadLocalRandom.current().nextDouble(-2.0, 2.0))
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal price = base.add(delta).max(new BigDecimal("0.01"));

            // Modest quantity, two decimals to match SCALE_FACTOR=100
            BigDecimal quantity = BigDecimal.valueOf(ThreadLocalRandom.current().nextDouble(0.1, 2.0))
                    .setScale(2, RoundingMode.HALF_UP);

            engineGatewayService.sendNewOrderCommand(price, quantity, side);
        } catch (Exception ignored) {
            // Avoid spamming logs if engine is not yet ready; feeder will retry on next tick
        }
    }
} 