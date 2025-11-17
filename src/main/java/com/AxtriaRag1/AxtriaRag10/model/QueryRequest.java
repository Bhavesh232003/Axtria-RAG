package com.AxtriaRag1.AxtriaRag10.model;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class QueryRequest {

    @NotBlank(message = "Query cannot be empty")
    @Size(min = 3, max = 1000, message = "Query must be between 3 and 1000 characters")
    private String query;

    private String conversationId;

    @Min(value = 1, message = "Must retrieve at least 1 document")
    @Max(value = 5, message = "Maximum 5 documents can be retrieved")
    private Integer maxResults = 3;

    private Boolean includeHistory = true;

    public String getQuery() {
        return query;
    }

    public void setQuery(String query) {
        this.query = query;
    }

    public String getConversationId() {
        return conversationId;
    }

    public void setConversationId(String conversationId) {
        this.conversationId = conversationId;
    }

    public Integer getMaxResults() {
        return maxResults;
    }

    public void setMaxResults(Integer maxResults) {
        this.maxResults = maxResults;
    }

    public Boolean getIncludeHistory() {
        return includeHistory;
    }

    public void setIncludeHistory(Boolean includeHistory) {
        this.includeHistory = includeHistory;
    }
}