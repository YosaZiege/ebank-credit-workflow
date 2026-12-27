package dev.yosa.ebank.telegram;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;

@Component
class CreditMcpClient {
    private record Token(@JsonProperty("access_token") String value) {}
    private final ObjectMapper json;
    private final String baseUrl;
    private final String tokenUrl;
    private final String secret;
    private final RestClient oidc;

    CreditMcpClient(ObjectMapper json, @Value("${credit.mcp.base-url}") String baseUrl,
                    @Value("${credit.mcp.token-url}") String tokenUrl, @Value("${credit.mcp.client-secret}") String secret) {
        Assert.hasText(secret, "CREDIT_BOT_SECRET is required");
        this.json = json; this.baseUrl = baseUrl; this.tokenUrl = tokenUrl; this.secret = secret;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(5));
        oidc = RestClient.builder().requestFactory(factory).build();
    }

    String call(String tool, Map<String, Object> args) {
        var form = new LinkedMultiValueMap<String, String>();
        form.add("grant_type", "client_credentials");
        var token = oidc.post().uri(tokenUrl).headers(h -> h.setBasicAuth("credit-telegram", secret))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(Token.class);
        if (token == null || token.value() == null) throw new IllegalStateException("Missing MCP access token");
        var transport = HttpClientStreamableHttpTransport.builder(baseUrl).endpoint("/mcp")
                .openConnectionOnStartup(false).connectTimeout(Duration.ofSeconds(5))
                .customizeRequest(request -> request.header("Authorization", "Bearer " + token.value())).build();
        try (var client = McpClient.sync(transport).requestTimeout(Duration.ofSeconds(8)).build()) {
            client.initialize();
            var result = client.callTool(new CallToolRequest(tool, args));
            if (Boolean.TRUE.equals(result.isError())) throw new IllegalStateException("MCP tool call failed");
            String text = result.content().stream().filter(TextContent.class::isInstance).map(TextContent.class::cast)
                    .map(TextContent::text).findFirst().orElseThrow();
            return message(text);
        }
    }

    private String message(String text) {
        if (!(text.startsWith("{") || text.startsWith("\""))) return text;
        try {
            JsonNode node = json.readTree(text);
            if (node.isTextual()) return node.asText();
            if (node.hasNonNull("message")) return node.get("message").asText();
            throw new IllegalStateException("Unexpected MCP response");
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Invalid MCP response", e);
        }
    }
}
