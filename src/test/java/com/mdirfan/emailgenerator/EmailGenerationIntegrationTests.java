package com.mdirfan.emailgenerator;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "logging.level.org.springframework.web=DEBUG")
@ExtendWith(OutputCaptureExtension.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EmailGenerationIntegrationTests {

    private static final String TEST_KEY = "test-only-authorization-value";
    private static final String TEST_PURPOSE = "Confirm we received the customer's return request";
    private static final String TEST_BODY = "Hi Jordan,\n\nWe received your return request.";
    private static final String PROVIDER_PATH = "/v1/chat/completions";
    private static final AtomicReference<UpstreamRequest> UPSTREAM_REQUEST = new AtomicReference<>();
    private static final AtomicReference<HttpHandler> UPSTREAM_RESPONSE = new AtomicReference<>();
    private static final HttpServer PROVIDER = startProvider();

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JsonMapper jsonMapper;

    private MockMvc mvc;

    @DynamicPropertySource
    static void configureProvider(DynamicPropertyRegistry registry) {
        registry.add("ai.api-key", () -> TEST_KEY);
        registry.add("ai.model", () -> "mock-model");
        registry.add("ai.api-url", () -> "http://127.0.0.1:" + PROVIDER.getAddress().getPort() + PROVIDER_PATH);
        registry.add("ai.read-timeout", () -> "1s");
    }

    @BeforeAll
    void setUpMvc() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @BeforeEach
    void resetProvider() {
        UPSTREAM_REQUEST.set(null);
        respondWith(500, "Unexpected provider call");
    }

    @AfterAll
    static void stopProvider() {
        PROVIDER.stop(0);
    }

    @Test
    void returnsGeneratedEmailAndSendsProviderRequest(CapturedOutput output) throws Exception {
        respondWith(200, completion(jsonMapper.writeValueAsString(Map.of("subject", "Return request received",
                "body", TEST_BODY))));

        generate(validRequest())
                .andExpect(status().isOk())
                .andExpect(content().json(jsonMapper.writeValueAsString(Map.of("subject", "Return request received",
                        "body", TEST_BODY)), JsonCompareMode.STRICT));

        UpstreamRequest request = UPSTREAM_REQUEST.get();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.authorization()).isEqualTo("Bearer " + TEST_KEY);
        assertThat(request.contentType()).startsWith(MediaType.APPLICATION_JSON_VALUE);
        var payload = jsonMapper.readTree(request.body());
        assertThat(payload.path("model").stringValue()).isEqualTo("mock-model");
        assertThat(payload.path("response_format").path("type").stringValue()).isEqualTo("json_object");
        assertThat(payload.path("max_completion_tokens").intValue()).isPositive();
        assertThat(payload.path("messages").path(0).path("role").stringValue()).isEqualTo("system");
        var userMessage = payload.path("messages").path(1);
        assertThat(userMessage.path("role").stringValue()).isEqualTo("user");
        assertThat(jsonMapper.readTree(userMessage.path("content").stringValue()))
                .isEqualTo(jsonMapper.readTree(validRequest()));
        assertThat(output.getAll()).containsPattern("AI call outcome=SUCCESS duration_ms=\\d+")
                .doesNotContain(TEST_KEY, TEST_PURPOSE, "We received your return request.");
    }

    @Test
    void rejectsBlankAndMissingFieldsWithoutCallingProvider() throws Exception {
        generate("""
                {"purpose":" ","tone":"friendly"}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_request"))
                .andExpect(jsonPath("$.field_errors.purpose").exists())
                .andExpect(jsonPath("$.field_errors.recipient_name").exists());
        assertThat(UPSTREAM_REQUEST.get()).isNull();
    }

    @Test
    void rejectsOversizedInputWithoutEchoingIt(CapturedOutput output) throws Exception {
        String privateValue = "private-customer-value";
        String oversizedPurpose = privateValue + "x".repeat(1000);
        generate(jsonMapper.writeValueAsString(Map.of("purpose", oversizedPurpose, "recipient_name", "Jordan",
                "tone", "warm")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field_errors.purpose").exists())
                .andExpect(content().string(not(containsString(privateValue))));
        assertThat(UPSTREAM_REQUEST.get()).isNull();
        assertThat(output.getAll()).doesNotContain(privateValue);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{", "{\"purpose\":42,\"recipient_name\":\"Jordan\",\"tone\":\"warm\"}",
            "{\"purpose\":\"hello\",\"purpose\":\"duplicate\"}", "{} {}"})
    void rejectsInvalidJsonWithoutCallingProvider(String input) throws Exception {
        generate(input).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid_json"));
        assertThat(UPSTREAM_REQUEST.get()).isNull();
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 429, 500})
    void sanitizesProviderHttpFailures(int upstreamStatus, CapturedOutput output) throws Exception {
        String upstreamError = TEST_KEY + " " + TEST_PURPOSE;
        respondWith(upstreamStatus, upstreamError);

        generate(validRequest()).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("ai_upstream_failure"))
                .andExpect(content().string(not(containsString(TEST_KEY))))
                .andExpect(content().string(not(containsString(TEST_PURPOSE))));
        assertThat(output.getAll()).containsPattern("AI call outcome=UPSTREAM_FAILURE duration_ms=\\d+")
                .doesNotContain(TEST_KEY, TEST_PURPOSE);
    }

    @Test
    void doesNotFollowProviderRedirects() throws Exception {
        AtomicReference<String> redirectedAuthorization = new AtomicReference<>();
        var redirect = PROVIDER.createContext("/redirected", exchange -> {
            try (exchange) {
                redirectedAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
                send(exchange, 200, "{}");
            }
        });
        UPSTREAM_RESPONSE.set(exchange -> {
            exchange.getResponseHeaders().set("Location", "/redirected");
            exchange.sendResponseHeaders(307, -1);
        });

        try {
            generate(validRequest()).andExpect(status().isBadGateway())
                    .andExpect(jsonPath("$.code").value("ai_upstream_failure"));
            assertThat(redirectedAuthorization.get()).isNull();
        } finally {
            PROVIDER.removeContext(redirect);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not JSON", "{\"choices\":[]}"})
    void rejectsMalformedProviderEnvelope(String envelope) throws Exception {
        respondWith(200, envelope);
        expectInvalidProviderResponse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"```json\n{}\n```", "{\"subject\":123,\"body\":\"Text\"}",
            "{\"subject\":\"Hello\",\"body\":\" \"}", "{\"subject\":\"A\\r\\nB\",\"body\":\"Text\"}",
            "{\"subject\":\"Hello\",\"body\":\"Text\"} {}", "{\"subject\":\"Hello\",\"body\":\"Text\",\"extra\":5}"})
    void rejectsInvalidGeneratedEmail(String email) throws Exception {
        respondWith(200, completion(email));
        expectInvalidProviderResponse();
    }

    @Test
    void rejectsOversizedProviderBody() throws Exception {
        respondWith(200, completion("x".repeat(65_536)));
        expectInvalidProviderResponse();
    }

    @Test
    void timesOutWhenProviderStallsWhileWritingBody(CapturedOutput output) throws Exception {
        CountDownLatch releaseProvider = new CountDownLatch(1);
        UPSTREAM_RESPONSE.set(exchange -> {
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write('{');
            exchange.getResponseBody().flush();
            try {
                releaseProvider.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        });

        try {
            generate(validRequest()).andExpect(status().isGatewayTimeout())
                    .andExpect(jsonPath("$.code").value("ai_timeout"));
            assertThat(output.getAll()).containsPattern("AI call outcome=TIMEOUT duration_ms=\\d+");
        } finally {
            releaseProvider.countDown();
        }
    }

    private void expectInvalidProviderResponse() throws Exception {
        generate(validRequest()).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("ai_invalid_response"));
    }

    private ResultActions generate(String body) throws Exception {
        return mvc.perform(post("/api/v1/emails/generate").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String validRequest() {
        return jsonMapper.writeValueAsString(Map.of("purpose", TEST_PURPOSE, "recipient_name", "Jordan", "tone", "warm"));
    }

    private String completion(String message) {
        return jsonMapper.writeValueAsString(Map.of("choices", List.of(Map.of("finish_reason", "stop",
                "message", Map.of("content", message)))));
    }

    private static void respondWith(int status, String body) {
        UPSTREAM_RESPONSE.set(exchange -> send(exchange, status, body));
    }

    private static void send(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", MediaType.APPLICATION_JSON_VALUE);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private static HttpServer startProvider() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext(PROVIDER_PATH, exchange -> {
                try (exchange) {
                    UPSTREAM_REQUEST.set(new UpstreamRequest(exchange.getRequestMethod(),
                            exchange.getRequestHeaders().getFirst("Authorization"),
                            exchange.getRequestHeaders().getFirst("Content-Type"),
                            exchange.getRequestBody().readAllBytes()));
                    UPSTREAM_RESPONSE.get().handle(exchange);
                }
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private record UpstreamRequest(String method, String authorization, String contentType, byte[] body) {
    }
}
