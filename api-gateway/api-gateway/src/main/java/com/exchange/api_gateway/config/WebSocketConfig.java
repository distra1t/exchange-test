package com.exchange.api_gateway.config;

import com.exchange.api_gateway.service.MarketDataHandler;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final MarketDataHandler marketDataHandler;

    public WebSocketConfig(MarketDataHandler marketDataHandler) {
        this.marketDataHandler = marketDataHandler;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(marketDataHandler, "/marketdata")
                .setAllowedOrigins("*");
    }
}