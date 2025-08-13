package com.exchange.api_gateway.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Component
public class MarketDataHandler extends TextWebSocketHandler {

    private final List<WebSocketSession> sessions = new CopyOnWriteArrayList<>();
    private final Map<String, Object> sessionLocks = new ConcurrentHashMap<>();
    private final ObjectMapper mapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        System.out.println("WebSocket connection established: " + session.getId());
        sessions.add(session);
        sessionLocks.put(session.getId(), new Object());
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        System.out.println("WebSocket connection closed: " + session.getId());
        sessions.remove(session);
        sessionLocks.remove(session.getId());
    }

    // This method will be called by our simulator to send data
    public void broadcast(Object data) {
        String messagePayload;
        try {
            messagePayload = mapper.writeValueAsString(data);
        } catch (IOException e) {
            System.err.println("Error serializing market data: " + e.getMessage());
            return;
        }

        for (WebSocketSession session : sessions) {
            if (!session.isOpen()) {
                continue;
            }
            Object lock = sessionLocks.computeIfAbsent(session.getId(), k -> new Object());
            synchronized (lock) {
                try {
                    session.sendMessage(new TextMessage(messagePayload));
                } catch (Exception e) {
                    System.err.println("Error broadcasting to session " + session.getId() + ": " + e.getMessage());
                    try {
                        session.close(CloseStatus.SERVER_ERROR);
                    } catch (Exception ignored) {}
                    sessions.remove(session);
                    sessionLocks.remove(session.getId());
                }
            }
        }
    }
}