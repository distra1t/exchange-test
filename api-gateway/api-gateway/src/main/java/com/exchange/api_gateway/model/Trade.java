package com.exchange.api_gateway.model;

import java.math.BigDecimal;
import java.time.Instant;

// Using 'record' for a concise, immutable data carrier. Perfect for DTOs.
public record Trade(
    String side,
    BigDecimal price,
    BigDecimal quantity,
    Instant timestamp
) {}