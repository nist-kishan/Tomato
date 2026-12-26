package com.tomato.support;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * OpenAI-compatible LLM responder (defaults to OpenRouter openrouter/free).
 * Falls back automatically to {@link TemplateSupportResponder} when no API key
 * is configured, on timeouts, rate limits (429), or any upstream failure.
 */
@Component
@Primary
public class OpenRouterSupportResponder implements SupportResponder {

    private static final Logger log = LoggerFactory.getLogger(OpenRouterSupportResponder.class);
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofSeconds(4);

    private final TemplateSupportResponder fallback;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final String apiKey;
    private final String baseUrl;
    private final String model;
    private final Duration requestTimeout;

    @Autowired
    public OpenRouterSupportResponder(
            TemplateSupportResponder fallback,
            ObjectMapper objectMapper,
            @Value("${tomato.llm.api-key:}") String apiKey,
            @Value("${tomato.llm.base-url:https://openrouter.ai/api/v1/chat/completions}") String baseUrl,
            @Value("${tomato.llm.model:openrouter/free}") String model,
            @Value("${tomato.llm.timeout-seconds:4}") long timeoutSeconds) {
        this(
                fallback,
                objectMapper,
                HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build(),
                apiKey,
                baseUrl,
                model,
                timeoutSeconds > 0 ? Duration.ofSeconds(timeoutSeconds) : DEFAULT_REQUEST_TIMEOUT
        );
    }

    OpenRouterSupportResponder(
            TemplateSupportResponder fallback,
            ObjectMapper objectMapper,
            HttpClient httpClient,
            String apiKey,
            String baseUrl,
            String model) {
        this(fallback, objectMapper, httpClient, apiKey, baseUrl, model, DEFAULT_REQUEST_TIMEOUT);
    }

    OpenRouterSupportResponder(
            TemplateSupportResponder fallback,
            ObjectMapper objectMapper,
            HttpClient httpClient,
            String apiKey,
            String baseUrl,
            String model,
            Duration requestTimeout) {
        this.fallback = fallback;
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.baseUrl = baseUrl == null ? "" : baseUrl.trim();
        this.model = model == null ? "" : model.trim();
        this.requestTimeout = requestTimeout == null ? DEFAULT_REQUEST_TIMEOUT : requestTimeout;
    }

    @Override
    public String respond(OrderSupportContext ctx, List<DetectedDelay> delays, String question) {
        if (apiKey.isEmpty() || baseUrl.isEmpty() || model.isEmpty()) {
            return fallback.respond(ctx, delays, question);
        }

        try {
            String requestBody = objectMapper.writeValueAsString(Map.of(
                    "model", model,
                    "temperature", 0.2,
                    "max_tokens", 1200,
                    "reasoning", Map.of("effort", "low", "exclude", true),
                    "messages", List.of(
                            Map.of("role", "system", "content", buildSystemPrompt()),
                            Map.of("role", "user", "content", buildUserPrompt(ctx, delays, question))
                    )
            ));

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl))
                    .timeout(requestTimeout)
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .header("X-Title", "Tomato Live")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("LLM request failed with status {}; falling back to template responder", response.statusCode());
                return fallback.respond(ctx, delays, question);
            }

            JsonNode root = objectMapper.readTree(response.body());
            String content = root.path("choices").path(0).path("message").path("content").asString("").trim();
            if (content.isEmpty()) {
                log.warn("LLM returned empty content; falling back to template responder");
                return fallback.respond(ctx, delays, question);
            }
            return content;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.warn("LLM request interrupted; falling back to template responder");
            return fallback.respond(ctx, delays, question);
        } catch (Exception ex) {
            log.warn("LLM request failed ({}); falling back to template responder", ex.getMessage());
            return fallback.respond(ctx, delays, question);
        }
    }

    private static String buildSystemPrompt() {
        return "You are a concise, polite food delivery support assistant for Tomato Live. "
                + "Answer strictly using the verified order facts provided by the server. "
                + "Never invent ETAs, refunds, promo codes, or facts not present in the context. "
                + "Keep your answer to 2-3 short sentences.";
    }

    private static String buildUserPrompt(OrderSupportContext ctx, List<DetectedDelay> delays, String question) {
        String delaySummary = delays.isEmpty()
                ? "None"
                : delays.stream().map(d -> d.reason() + ": " + d.detail()).collect(Collectors.joining("; "));
        String location = ctx.riderLocation()
                .map(l -> "(" + l.lat() + ", " + l.lng() + ")")
                .orElse("unavailable");
        String timeline = ctx.timeline().isEmpty()
                ? "none"
                : ctx.timeline().stream().map(e -> e.type()).collect(Collectors.joining(" -> "));

        return "Verified order facts:\n"
                + "- Status: " + ctx.order().status() + "\n"
                + "- Payment: " + ctx.order().paymentStatus() + "\n"
                + "- ETA: " + ctx.eta().minutes() + " min (" + ctx.eta().remainingDistanceKm() + " km remaining)\n"
                + "- Rider location: " + location + "\n"
                + "- Delay reasons: " + delaySummary + "\n"
                + "- Timeline: " + timeline + "\n\n"
                + "Customer question: " + question;
    }
}
