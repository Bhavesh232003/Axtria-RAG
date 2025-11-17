package com.AxtriaRag1.AxtriaRag10.service;

import org.springframework.stereotype.Service;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.HashMap;
import java.util.Map;

/**
 * Simple statistics tracking service
 */
@Service
public class SimpleStatsService {
    
    private final AtomicInteger totalQueries = new AtomicInteger(0);
    private final AtomicInteger successfulQueries = new AtomicInteger(0);
    private final AtomicLong totalProcessingTime = new AtomicLong(0);
    
    /**
     * Record a query execution
     */
    public void recordQuery(boolean success, long processingTimeMs) {
        totalQueries.incrementAndGet();
        if (success) {
            successfulQueries.incrementAndGet();
        }
        totalProcessingTime.addAndGet(processingTimeMs);
    }
    
    /**
     * Get simple statistics
     */
    public Map<String, Object> getStatistics() {
        Map<String, Object> stats = new HashMap<>();
        int total = totalQueries.get();
        
        stats.put("totalQueries", total);
        stats.put("successfulQueries", successfulQueries.get());
        stats.put("failedQueries", total - successfulQueries.get());
        
        if (total > 0) {
            stats.put("avgProcessingTimeMs", totalProcessingTime.get() / total);
            stats.put("successRate", (successfulQueries.get() * 100.0) / total);
        } else {
            stats.put("avgProcessingTimeMs", 0);
            stats.put("successRate", 0.0);
        }
        
        return stats;
    }
    
    /**
     * Reset statistics
     */
    public void reset() {
        totalQueries.set(0);
        successfulQueries.set(0);
        totalProcessingTime.set(0);
    }
}