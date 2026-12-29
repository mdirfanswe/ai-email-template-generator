package com.mdirfan.emailgenerator.client;

import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import com.mdirfan.emailgenerator.client.AIException.Reason;
import com.mdirfan.emailgenerator.dto.EmailResponse;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
public class AIClient {

    private static final Logger LOGGER = LoggerFactory.getLogger(AIClient.class);
    private static final int MAX_RESPONSE_BYTES = 64 * 1024;
    private static final int MAX_COMPLETION_TOKENS = 512;

    private final RestClient restClient;
    private final JsonMapper jsonMapper;
    private final Validator validator;
    private final String apiKey;
    private final URI endpoint;
    private final String model;

    public AIClient(RestClient aiRestClient, JsonMapper jsonMapper, Validator validator,
                    @Value("${ai.api-key}") String apiKey, @Value("${ai.api-url}") String apiUrl,
                    @Value("${ai.model}") String model) {
        this.restClient = aiRestClient;
        this.jsonMapper = jsonMapper;
        this.validator = validator;
        this.apiKey = apiKey.strip();
        this.endpoint = parseEndpoint(apiUrl.strip());
        this.model = model.strip();
    }

    public EmailResponse generate(List<Map<String, String>> messages) {
        if (endpoint == null || model.isBlank() || !apiKey.matches("[!-~]+")) {
            throw new AIException(Reason.NOT_CONFIGURED);
        }

        byte[] payload = jsonMapper.writeValueAsBytes(Map.of("model", model, "messages", messages,
                "response_format", Map.of("type", "json_object"), "max_completion_tokens", MAX_COMPLETION_TOKENS));
        long started = System.nanoTime();
        String outcome = "FAILED";
        try {
            EmailResponse email = callProvider(payload);
            outcome = "SUCCESS";
            return email;
        } catch (AIException exception) {
            outcome = exception.reason().name();
            throw exception;
        } finally {
            LOGGER.info("AI call outcome={} duration_ms={}", outcome,
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
        }
    }

    private EmailResponse callProvider(byte[] payload) {
        try {
            return restClient.post().uri(endpoint)
                    .headers(headers -> headers.setBearerAuth(apiKey))
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(output -> output.write(payload))
                    .exchange((request, response) -> {
                        boolean successful = response.getStatusCode().is2xxSuccessful();
                        try (var body = response.getBody()) {
                            if (!successful) {
                                throw new AIException(Reason.UPSTREAM_FAILURE);
                            }
                            byte[] bytes = body.readNBytes(MAX_RESPONSE_BYTES + 1);
                            if (bytes.length > MAX_RESPONSE_BYTES) {
                                throw new AIException(Reason.INVALID_RESPONSE);
                            }
                            return parseEmail(bytes);
                        }
                    });
        } catch (ResourceAccessException exception) {
            throw new AIException(exception.contains(SocketTimeoutException.class)
                    ? Reason.TIMEOUT : Reason.UPSTREAM_FAILURE);
        } catch (JacksonException exception) {
            throw new AIException(Reason.INVALID_RESPONSE);
        }
    }

    private EmailResponse parseEmail(byte[] bytes) {
        JsonNode choice = jsonMapper.readTree(bytes).path("choices").path(0);
        JsonNode finishReason = choice.path("finish_reason");
        JsonNode message = choice.path("message");
        JsonNode content = message.path("content");
        if (!content.isString() || message.hasNonNull("refusal")
                || (!finishReason.isMissingNode() && !"stop".equals(finishReason.stringValue(null)))) {
            throw new AIException(Reason.INVALID_RESPONSE);
        }

        JsonNode email = jsonMapper.readTree(content.stringValue());
        if (!email.isObject() || email.size() != 2
                || !email.path("subject").isString() || !email.path("body").isString()) {
            throw new AIException(Reason.INVALID_RESPONSE);
        }
        EmailResponse result = new EmailResponse(email.path("subject").stringValue(), email.path("body").stringValue());
        if (!validator.validate(result).isEmpty()) {
            throw new AIException(Reason.INVALID_RESPONSE);
        }
        return result;
    }

    private static URI parseEndpoint(String value) {
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException exception) {
            return null;
        }
        String host = uri.getHost();
        if (host == null || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                || uri.getPort() > 65535 || uri.getPort() == 0) {
            return null;
        }
        boolean loopback = "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "[::1]".equals(host);
        if ("https".equalsIgnoreCase(uri.getScheme()) || ("http".equalsIgnoreCase(uri.getScheme()) && loopback)) {
            return uri;
        }
        return null;
    }
}
