package com.AxtriaRag1.AxtriaRag10.controller;

import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.SystemPromptTemplate;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.transformer.splitter.TextSplitter;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Async;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.AxtriaRag1.AxtriaRag10.model.ChatResponse;
import com.AxtriaRag1.AxtriaRag10.model.ConversationHistory;
import com.AxtriaRag1.AxtriaRag10.model.QueryRequest;
import com.AxtriaRag1.AxtriaRag10.service.SimpleStatsService;

import jakarta.annotation.PostConstruct;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1")
public class RAGController {

    private static final Logger logger = LoggerFactory.getLogger(RAGController.class);

    private final ChatClient chatClient;
    private final EmbeddingModel embeddingModel;
    private final SimpleStatsService statsService;
    private SimpleVectorStore vectorStore;
    private String template;
    
    // Conversation history management
    private final Map<String, ConversationHistory> conversationHistories = new ConcurrentHashMap<>();

    @Value("${file.path}")
    private Resource resource;

    @Value("${vector.store.path:vectorstore.json}")
    private String vectorStorePath;

    // OPTIMIZED: Larger chunks for better performance and context
    @Value("${document.chunk.size:1200}")
    private int chunkSize;

    @Value("${document.chunk.overlap:300}")
    private int chunkOverlap;

    @Value("${rag.max.context.length:2000}")
    private int maxContextLength;

    // NEW: Similarity search threshold
    @Value("${rag.similarity.threshold:0.7}")
    private double similarityThreshold;

    public RAGController(EmbeddingModel embeddingModel, 
                        ChatClient.Builder chatClientBuilder,
                        SimpleStatsService statsService) {
        this.embeddingModel = embeddingModel;
        this.chatClient = chatClientBuilder.build();
        this.statsService = statsService;
    }

    @PostConstruct
    public void init() {
        long startTime = System.currentTimeMillis();
        logger.info("=== Initializing RAG System ===");
        logger.info("Chunk Size: {}, Overlap: {}", chunkSize, chunkOverlap);

        try {
            // Try to load existing vector store
            File vectorStoreFile = new File(vectorStorePath);
            if (vectorStoreFile.exists()) {
                logger.info("Loading existing vector store from: {}", vectorStorePath);
                logger.info("File size: {} KB", vectorStoreFile.length() / 1024);
                
                vectorStore = SimpleVectorStore.builder(embeddingModel).build();
                vectorStore.load(vectorStoreFile);
                logger.info("✅ Vector store loaded successfully");
            } else {
                logger.info("No existing vector store found. Creating new one...");
                initializeVectorStore();
            }

            // Initialize optimized prompt template
            template = """
                You are an AI assistant answering questions about Axtria based on the provided documents.
                
                INSTRUCTIONS:
                - Answer using ONLY the provided knowledge base
                - Be concise and accurate
                - If information is not available, say "I don't have that information"
                - Do not make assumptions
                
                CONVERSATION CONTEXT:
                {history}
                
                KNOWLEDGE BASE:
                {documents}
                """;

            long duration = System.currentTimeMillis() - startTime;
            logger.info("=== RAG System Ready in {} ms ===", duration);

        } catch (Exception e) {
            logger.error("❌ Failed to initialize RAG system", e);
            throw new RuntimeException("Failed to initialize RAG system", e);
        }
    }

    private void initializeVectorStore() throws IOException {
        logger.info("=== Starting Vector Store Initialization ===");
        long startTime = System.currentTimeMillis();
        
        vectorStore = SimpleVectorStore.builder(embeddingModel).build();

        // Extract text from PDF
        logger.info("Step 1: Extracting text from PDF...");
        long pdfStart = System.currentTimeMillis();
        String text = extractTextFromPdf();

        if (text == null || text.trim().isEmpty()) {
            throw new RuntimeException("No text extracted from PDF");
        }

        logger.info("✅ Extracted {} characters from PDF in {} ms", 
                    text.length(), System.currentTimeMillis() - pdfStart);

        // CRITICAL FIX: Create document with comprehensive metadata
        logger.info("Step 2: Creating document with metadata...");
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("source", "Axtria1.pdf");
        metadata.put("type", "pdf");
        metadata.put("indexed_at", LocalDateTime.now().toString());
        metadata.put("total_chars", text.length());
        
        Document document = new Document(text, metadata);
        
        // OPTIMIZED: Use larger chunks for better performance
        logger.info("Step 3: Splitting into chunks (size: {}, overlap: {})...", 
                    chunkSize, chunkOverlap);
        long splitStart = System.currentTimeMillis();
        
        TextSplitter textSplitter = new TokenTextSplitter(
            chunkSize,      // Increased from 800 to 1200
            chunkOverlap,   // Increased from 200 to 300
            5,              // Min chunk size
            10000,          // Max chunk size
            true            // Keep separator
        );
        
        List<Document> chunks = textSplitter.apply(List.of(document));
        logger.info("✅ Created {} chunks in {} ms", 
                    chunks.size(), System.currentTimeMillis() - splitStart);

        // CRITICAL FIX: Ensure ALL chunks have metadata
        logger.info("Step 4: Applying metadata to all chunks...");
        List<Document> chunksWithMetadata = new ArrayList<>();
        
        for (int i = 0; i < chunks.size(); i++) {
            Document chunk = chunks.get(i);
            Map<String, Object> chunkMetadata = new HashMap<>();
            
            // Copy original metadata
            chunkMetadata.put("source", "Axtria1.pdf");
            chunkMetadata.put("type", "pdf");
            chunkMetadata.put("chunk_index", i);
            chunkMetadata.put("total_chunks", chunks.size());
            chunkMetadata.put("chunk_size", chunk.getText().length());
            
            // Create new document with metadata
            Document chunkWithMetadata = new Document(chunk.getText(), chunkMetadata);
            chunksWithMetadata.add(chunkWithMetadata);
        }

        // Verify metadata on first chunk
        if (!chunksWithMetadata.isEmpty()) {
            logger.info("✅ Sample chunk metadata: {}", chunksWithMetadata.get(0).getMetadata());
        }

        // Add chunks to vector store with embeddings
        logger.info("Step 5: Generating embeddings and adding to vector store...");
        long embedStart = System.currentTimeMillis();
        vectorStore.accept(chunksWithMetadata);
        logger.info("✅ Embeddings generated in {} ms", System.currentTimeMillis() - embedStart);

        // Persist vector store
        logger.info("Step 6: Saving vector store to disk...");
        File vectorStoreFile = new File(vectorStorePath);
        vectorStore.save(vectorStoreFile);
        logger.info("✅ Vector store saved to: {} ({} KB)", 
                    vectorStorePath, vectorStoreFile.length() / 1024);

        long totalTime = System.currentTimeMillis() - startTime;
        logger.info("=== Vector Store Initialization Complete in {} ms ===", totalTime);
        logger.info("Total chunks: {}, Avg chunk size: {} chars", 
                    chunksWithMetadata.size(), 
                    text.length() / chunksWithMetadata.size());
    }

    private String extractTextFromPdf() {
        PDDocument pdDocument = null;
        try {
            byte[] pdfBytes = resource.getInputStream().readAllBytes();
            pdDocument = org.apache.pdfbox.Loader.loadPDF(pdfBytes);
            PDFTextStripper pdfStripper = new PDFTextStripper();
            String text = pdfStripper.getText(pdDocument);
            return text;
        } catch (IOException e) {
            logger.error("❌ Error extracting text from PDF", e);
            return null;
        } finally {
            if (pdDocument != null) {
                try {
                    pdDocument.close();
                } catch (IOException e) {
                    logger.error("Error closing PDF document", e);
                }
            }
        }
    }

    @PostMapping("/rag")
    public ResponseEntity<ChatResponse> rag(@Valid @RequestBody QueryRequest request) {
        long startTime = System.currentTimeMillis();
        logger.info("📥 Query received: '{}' [conversationId: {}]", 
                    request.getQuery(), request.getConversationId());

        try {
            // Generate conversation ID if not provided
            if (request.getConversationId() == null || request.getConversationId().isEmpty()) {
                request.setConversationId(UUID.randomUUID().toString());
                logger.debug("Generated new conversation ID: {}", request.getConversationId());
            }

            // OPTIMIZED: Vector search with similarity threshold
            long searchStart = System.currentTimeMillis();
            int maxResults = request.getMaxResults() != null ? request.getMaxResults() : 3;
            
            // Use CORRECT SearchRequest API (builder pattern)
            SearchRequest.Builder searchBuilder = SearchRequest.builder()
                    .query(request.getQuery())
                    .topK(maxResults);
            
            // Add similarity threshold if configured
            if (similarityThreshold > 0.0) {
                searchBuilder.similarityThreshold(similarityThreshold);
            }
            
            List<Document> relevantDocuments = vectorStore.similaritySearch(searchBuilder.build());
            
            long searchTime = System.currentTimeMillis() - searchStart;
            logger.info("🔍 Vector search: {} docs in {} ms", relevantDocuments.size(), searchTime);

            // Log document scores if available
            if (!relevantDocuments.isEmpty() && logger.isDebugEnabled()) {
                relevantDocuments.forEach(doc -> {
                    logger.debug("  - Chunk {}: {} chars", 
                                doc.getMetadata().get("chunk_index"),
                                doc.getText().length());
                });
            }

            // OPTIMIZED: Smart truncation - preserve full chunks up to limit
            String relevantDocs = relevantDocuments.stream()
                    .map(Document::getText)
                    .map(text -> {
                        if (text.length() > maxContextLength) {
                            // Truncate at sentence boundary if possible
                            int lastPeriod = text.lastIndexOf('.', maxContextLength);
                            if (lastPeriod > maxContextLength / 2) {
                                return text.substring(0, lastPeriod + 1);
                            }
                            return text.substring(0, maxContextLength) + "...";
                        }
                        return text;
                    })
                    .collect(Collectors.joining("\n\n---\n\n"));

            logger.debug("📄 Context prepared: {} characters", relevantDocs.length());

            // Get conversation history
            String historyContext = "No previous conversation";
            if (Boolean.TRUE.equals(request.getIncludeHistory())) {
                historyContext = buildHistoryContext(request.getConversationId());
                logger.debug("💬 Including conversation history");
            }

            // OPTIMIZED: LLM generation with timing
            long llmStart = System.currentTimeMillis();
            
            Message systemMessage = new SystemPromptTemplate(template)
                    .createMessage(Map.of(
                            "documents", relevantDocs,
                            "history", historyContext
                    ));

            Message userMessage = new UserMessage(request.getQuery());
            Prompt prompt = new Prompt(List.of(systemMessage, userMessage));
            
            logger.debug("🤖 Sending to LLM...");
            ChatClient.CallResponseSpec res = chatClient.prompt(prompt).call();
            String responseText = res.content();
            
            long llmTime = System.currentTimeMillis() - llmStart;
            logger.info("🤖 LLM response: {} chars in {} ms", responseText.length(), llmTime);

            // Store conversation history
            storeConversationTurn(request.getConversationId(), request.getQuery(), responseText);

            // Build response with metadata
            ChatResponse chatResponse = new ChatResponse();
            chatResponse.setResponse(responseText);
            chatResponse.setResponseId(request.getConversationId());
            chatResponse.setDocumentsRetrieved(relevantDocuments.size());
            chatResponse.setProcessingTimeMs(System.currentTimeMillis() - startTime);
            
            // FIXED: Extract sources from metadata
            List<String> sources = relevantDocuments.stream()
                    .map(doc -> doc.getMetadata().get("source"))
                    .filter(source -> source != null)
                    .map(Object::toString)
                    .distinct()
                    .collect(Collectors.toList());
            
            chatResponse.setSources(sources);

            // Log performance breakdown
            long totalTime = chatResponse.getProcessingTimeMs();
            logger.info("✅ Response complete in {} ms [Search: {}ms ({:.1f}%), LLM: {}ms ({:.1f}%)]", 
                        totalTime, 
                        searchTime, (searchTime * 100.0 / totalTime),
                        llmTime, (llmTime * 100.0 / totalTime));

            // Record statistics
            statsService.recordQuery(true, totalTime);

            return ResponseEntity.ok(chatResponse);

        } catch (Exception e) {
            logger.error("❌ Query processing failed", e);
            
            long processingTime = System.currentTimeMillis() - startTime;
            statsService.recordQuery(false, processingTime);
            
            ChatResponse errorResponse = new ChatResponse();
            errorResponse.setResponse("An error occurred while processing your query. Please try again.");
            errorResponse.setResponseId(request.getConversationId());
            errorResponse.setProcessingTimeMs(processingTime);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(errorResponse);
        }
    }

    @Async
    @PostMapping("/rag/async")
    public CompletableFuture<ResponseEntity<ChatResponse>> ragAsync(@Valid @RequestBody QueryRequest request) {
        logger.info("📥 Async query received: '{}'", request.getQuery());
        return CompletableFuture.supplyAsync(() -> {
            try {
                return rag(request);
            } catch (Exception e) {
                logger.error("❌ Async query failed", e);
                ChatResponse errorResponse = new ChatResponse();
                errorResponse.setResponse("Async processing failed: " + e.getMessage());
                errorResponse.setProcessingTimeMs(0L);
                errorResponse.setResponseId(request.getConversationId());
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(errorResponse);
            }
        });
    }

    @GetMapping("/conversation/{conversationId}")
    public ResponseEntity<ConversationHistory> getConversationHistory(@PathVariable String conversationId) {
        logger.debug("Retrieving conversation: {}", conversationId);
        ConversationHistory history = conversationHistories.get(conversationId);
        if (history == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(history);
    }

    @DeleteMapping("/conversation/{conversationId}")
    public ResponseEntity<Void> clearConversationHistory(@PathVariable String conversationId) {
        conversationHistories.remove(conversationId);
        logger.info("🗑️ Cleared conversation: {}", conversationId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/reload-vector-store")
    public ResponseEntity<String> reloadVectorStore() {
        try {
            logger.info("🔄 Reloading vector store...");
            long start = System.currentTimeMillis();
            initializeVectorStore();
            long duration = System.currentTimeMillis() - start;
            String message = String.format("Vector store reloaded successfully in %d ms", duration);
            logger.info("✅ {}", message);
            return ResponseEntity.ok(message);
        } catch (Exception e) {
            logger.error("❌ Error reloading vector store", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body("Failed to reload vector store: " + e.getMessage());
        }
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> healthCheck() {
        Map<String, Object> health = Map.of(
                "status", "UP",
                "vectorStoreLoaded", vectorStore != null,
                "activeConversations", conversationHistories.size(),
                "timestamp", LocalDateTime.now().toString(),
                "chunkSize", chunkSize,
                "chunkOverlap", chunkOverlap
        );
        return ResponseEntity.ok(health);
    }

    @GetMapping("/statistics")
    public ResponseEntity<Map<String, Object>> getStatistics() {
        return ResponseEntity.ok(statsService.getStatistics());
    }

    @GetMapping("/diagnostics")
    public ResponseEntity<Map<String, Object>> diagnostics() {
        Map<String, Object> diag = new HashMap<>();
        
        try {
            logger.info("🔬 Running diagnostics...");
            
            // Test 1: Vector search performance
            long searchStart = System.currentTimeMillis();
            SearchRequest searchRequest = SearchRequest.builder()
                    .query("test diagnostic query")
                    .topK(3)
                    .build();
            List<Document> docs = vectorStore.similaritySearch(searchRequest);
            long searchTime = System.currentTimeMillis() - searchStart;
            
            // Test 2: LLM response time (simple query)
            long llmStart = System.currentTimeMillis();
            Prompt testPrompt = new Prompt("Say 'Hello' in one word");
            String llmResponse = chatClient.prompt(testPrompt).call().content();
            long llmTime = System.currentTimeMillis() - llmStart;
            
            // Gather statistics
            int vectorStoreSize = docs.size();
            
            diag.put("status", "OK");
            diag.put("vectorSearchTimeMs", searchTime);
            diag.put("llmSimpleQueryTimeMs", llmTime);
            diag.put("vectorStoreDocuments", vectorStoreSize);
            diag.put("ollamaResponsive", llmResponse != null && !llmResponse.isEmpty());
            diag.put("llmSampleResponse", llmResponse);
            diag.put("activeConversations", conversationHistories.size());
            diag.put("timestamp", LocalDateTime.now().toString());
            diag.put("chunkConfiguration", Map.of(
                "chunkSize", chunkSize,
                "chunkOverlap", chunkOverlap,
                "maxContextLength", maxContextLength
            ));
            
            // Performance rating
            String performanceRating;
            if (searchTime < 500 && llmTime < 2000) {
                performanceRating = "EXCELLENT";
            } else if (searchTime < 1000 && llmTime < 5000) {
                performanceRating = "GOOD";
            } else if (searchTime < 3000 && llmTime < 10000) {
                performanceRating = "FAIR";
            } else {
                performanceRating = "POOR - Check Ollama configuration";
            }
            diag.put("performanceRating", performanceRating);
            
            // Detailed recommendations
            List<String> recommendations = new ArrayList<>();
            if (searchTime > 1000) {
                recommendations.add("Vector search is slow. Consider using faster embedding model.");
            }
            if (llmTime > 10000) {
                recommendations.add("LLM is very slow. Warm up Ollama or reduce num-predict tokens.");
            }
            if (vectorStoreSize < 10) {
                recommendations.add("Very few documents in vector store. Check PDF content.");
            }
            diag.put("recommendations", recommendations);
            
            logger.info("✅ Diagnostics: Vector={}ms, LLM={}ms, Rating={}", 
                       searchTime, llmTime, performanceRating);
            
        } catch (Exception e) {
            logger.error("❌ Diagnostics failed", e);
            diag.put("status", "ERROR");
            diag.put("error", e.getMessage());
            diag.put("errorType", e.getClass().getSimpleName());
        }
        
        return ResponseEntity.ok(diag);
    }

    @PostMapping("/statistics/reset")
    public ResponseEntity<String> resetStatistics() {
        statsService.reset();
        logger.info("📊 Statistics reset");
        return ResponseEntity.ok("Statistics reset successfully");
    }

    @DeleteMapping("/conversations/clear-all")
    public ResponseEntity<Map<String, Object>> clearAllConversations() {
        int cleared = conversationHistories.size();
        conversationHistories.clear();
        logger.info("🗑️ Cleared all {} conversations", cleared);
        
        Map<String, Object> response = Map.of(
            "message", "All conversations cleared",
            "conversationsCleared", cleared
        );
        return ResponseEntity.ok(response);
    }

    private String buildHistoryContext(String conversationId) {
        ConversationHistory history = conversationHistories.get(conversationId);
        if (history == null || history.getTurns().isEmpty()) {
            return "No previous conversation";
        }

        // Get last 3 turns for context
        List<ConversationHistory.ConversationTurn> recentTurns = history.getTurns().stream()
                .skip(Math.max(0, history.getTurns().size() - 3))
                .collect(Collectors.toList());

        return recentTurns.stream()
                .map(turn -> String.format("User: %s\nAssistant: %s", turn.getQuery(), turn.getResponse()))
                .collect(Collectors.joining("\n\n"));
    }

    private void storeConversationTurn(String conversationId, String query, String response) {
        ConversationHistory history = conversationHistories.computeIfAbsent(
                conversationId,
                ConversationHistory::new
        );
        history.addTurn(query, response);
    }
}