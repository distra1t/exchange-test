package com.exchange.api_gateway.controller;

import com.exchange.api_gateway.auction2.AuctionEngine;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.Map;

@Profile("auction2")
@RestController
@RequestMapping("/api/orders")
@CrossOrigin(origins = "*")
public class Auction2OrderController {

	private final AuctionEngine engine;

	public Auction2OrderController(AuctionEngine engine) {
		this.engine = engine;
	}

    public record NewOrderRequest(
            String type,
            String side,
            BigDecimal price,
            BigDecimal quantity,
            BigDecimal stopPrice,
            BigDecimal limitPrice,
            Integer twapDurationSec,
            Integer twapSlices
    ) {}

	@PostMapping
	public ResponseEntity<Map<String, String>> createOrder(@RequestBody NewOrderRequest request) {
		try {
			if (request.side() == null || (!request.side().equalsIgnoreCase("BUY") && !request.side().equalsIgnoreCase("SELL"))) {
				return ResponseEntity.badRequest().body(Map.of("error", "Invalid side"));
			}
			if (request.quantity() == null || request.quantity().compareTo(BigDecimal.ZERO) <= 0) {
				return ResponseEntity.badRequest().body(Map.of("error", "Quantity must be > 0"));
			}

            String type = request.type() == null ? "LIMIT" : request.type().toUpperCase();

            switch (type) {
                case "LIMIT" -> {
                    if (request.price() == null || request.price().compareTo(BigDecimal.ZERO) <= 0) {
                        return ResponseEntity.badRequest().body(Map.of("error", "Price must be > 0 for LIMIT orders"));
                    }
                }
                case "MARKET" -> {
                    // no extra validation
                }
                case "STOP_MARKET" -> {
                    if (request.stopPrice() == null || request.stopPrice().compareTo(BigDecimal.ZERO) <= 0) {
                        return ResponseEntity.badRequest().body(Map.of("error", "stopPrice must be > 0 for STOP_MARKET"));
                    }
                }
                case "STOP_LIMIT" -> {
                    if (request.stopPrice() == null || request.stopPrice().compareTo(BigDecimal.ZERO) <= 0) {
                        return ResponseEntity.badRequest().body(Map.of("error", "stopPrice must be > 0 for STOP_LIMIT"));
                    }
                    if (request.limitPrice() == null || request.limitPrice().compareTo(BigDecimal.ZERO) <= 0) {
                        return ResponseEntity.badRequest().body(Map.of("error", "limitPrice must be > 0 for STOP_LIMIT"));
                    }
                }
                case "TWAP_MARKET", "TWAP_LIMIT" -> {
                    if (request.twapDurationSec() == null || request.twapDurationSec() <= 0) {
                        return ResponseEntity.badRequest().body(Map.of("error", "twapDurationSec must be > 0 for TWAP"));
                    }
                    if (request.twapSlices() == null || request.twapSlices() <= 0) {
                        return ResponseEntity.badRequest().body(Map.of("error", "twapSlices must be > 0 for TWAP"));
                    }
                    if (type.equals("TWAP_LIMIT")) {
                        if (request.price() == null || request.price().compareTo(BigDecimal.ZERO) <= 0) {
                            return ResponseEntity.badRequest().body(Map.of("error", "price must be > 0 for TWAP_LIMIT"));
                        }
                    }
                }
                default -> {}
            }

            engine.submitOrder(
                    type,
                    request.side(),
                    request.price(),
                    request.quantity(),
                    request.stopPrice(),
                    request.limitPrice(),
                    request.twapDurationSec(),
                    request.twapSlices()
            );
			return ResponseEntity.ok(Map.of("status", "Order accepted"));
		} catch (Exception e) {
			return ResponseEntity.internalServerError().body(Map.of("error", "Could not accept order"));
		}
	}
}


