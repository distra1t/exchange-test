package com.exchange.api_gateway.controller;

import java.math.BigDecimal;
import java.util.Map;

import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.exchange.api_gateway.service.EngineGatewayService;

@Profile("engine")
@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final EngineGatewayService engineGateway;

    public OrderController(EngineGatewayService engineGateway) {
        this.engineGateway = engineGateway;
    }

    // A simple DTO (Data Transfer Object) class for the request body
    public record NewOrderRequest(String side, BigDecimal price, BigDecimal quantity) {}

    @PostMapping
    public ResponseEntity<Map<String, String>> createOrder(@RequestBody NewOrderRequest request) {
        try {
            engineGateway.sendNewOrderCommand(request.price(), request.quantity(), request.side());
            return ResponseEntity.ok(Map.of("status", "Order sent to engine"));
        } catch (Exception e) {
            System.err.println("Failed to send order to engine: " + e.getMessage());
            return ResponseEntity.internalServerError().body(Map.of("error", "Could not send order to engine"));
        }
    }
}