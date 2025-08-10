package com.exchange.api_gateway.model;

import java.math.BigDecimal;
import java.util.List;

public record OrderBookSnapshot(
    List<Level> bids,
    List<Level> asks
) {
    // A nested record for the price levels
    public record Level(BigDecimal price, BigDecimal quantity) {}
}