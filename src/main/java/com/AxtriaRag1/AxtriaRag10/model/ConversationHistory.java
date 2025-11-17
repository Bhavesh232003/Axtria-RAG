package com.AxtriaRag1.AxtriaRag10.model;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class ConversationHistory {

    private String conversationId;
    private List<ConversationTurn> turns;
    private LocalDateTime createdAt;
    private LocalDateTime lastUpdated;

    public ConversationHistory(String conversationId) {
        this.conversationId = conversationId;
        this.turns = new ArrayList<>();
        this.createdAt = LocalDateTime.now();
        this.lastUpdated = LocalDateTime.now();
    }

    public void addTurn(String query, String response) {
        turns.add(new ConversationTurn(query, response));
        this.lastUpdated = LocalDateTime.now();
    }

    public String getConversationId() {
        return conversationId;
    }

    public List<ConversationTurn> getTurns() {
        return turns;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getLastUpdated() {
        return lastUpdated;
    }

    public static class ConversationTurn {
        private String query;
        private String response;
        private LocalDateTime timestamp;

        public ConversationTurn(String query, String response) {
            this.query = query;
            this.response = response;
            this.timestamp = LocalDateTime.now();
        }

        public String getQuery() {
            return query;
        }

        public String getResponse() {
            return response;
        }

        public LocalDateTime getTimestamp() {
            return timestamp;
        }
    }
}