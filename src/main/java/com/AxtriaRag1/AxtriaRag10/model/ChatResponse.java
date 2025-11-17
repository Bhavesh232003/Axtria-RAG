package com.AxtriaRag1.AxtriaRag10.model;

import java.time.LocalDateTime;
import java.util.List;

public class ChatResponse {

    private String responseId;
    private String response;
    private LocalDateTime timestamp;
    private Integer documentsRetrieved;
    private Long processingTimeMs;
    private List<String> sources;

    public ChatResponse() {
        this.timestamp = LocalDateTime.now();
    }

    public String getResponseId() {
        return responseId;
    }

    public void setResponseId(String responseId) {
        this.responseId = responseId;
    }

    public String getResponse() {
        return response;
    }

    public void setResponse(String response) {
        this.response = response;
    }

    public LocalDateTime getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(LocalDateTime timestamp) {
        this.timestamp = timestamp;
    }

    public Integer getDocumentsRetrieved() {
        return documentsRetrieved;
    }

    public void setDocumentsRetrieved(Integer documentsRetrieved) {
        this.documentsRetrieved = documentsRetrieved;
    }

    public Long getProcessingTimeMs() {
        return processingTimeMs;
    }

    public void setProcessingTimeMs(Long processingTimeMs) {
        this.processingTimeMs = processingTimeMs;
    }

    public List<String> getSources() {
        return sources;
    }

    public void setSources(List<String> sources) {
        this.sources = sources;
    }
}