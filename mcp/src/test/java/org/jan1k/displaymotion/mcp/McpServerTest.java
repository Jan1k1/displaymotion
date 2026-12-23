package org.jan1k.displaymotion.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class McpServerTest {

    private McpServer server;

    @BeforeEach
    void start() throws IOException {
        server = new McpServer(0, "secret", "1.0", new McpServer.Tools() {
            @Override
            public JsonArray list() {
                return new JsonArray();
            }

            @Override
            public JsonArray call(String tool, JsonObject arguments) {
                if (!tool.equals("guide")) {
                    throw new IllegalArgumentException("no such tool");
                }
                return McpServer.text("hi");
            }
        });
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    private HttpResponse<String> post(String body, String... headers) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/mcp"))
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (headers.length > 0) {
            request.headers(headers);
        }
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private JsonObject result(String body) throws Exception {
        HttpResponse<String> response = post(body, "Authorization", "Bearer secret");
        assertEquals(200, response.statusCode());
        return JsonParser.parseString(response.body()).getAsJsonObject().getAsJsonObject("result");
    }

    @Test
    void needsTheTokenAndALocalOrigin() throws Exception {
        String ping = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}";

        assertEquals(401, post(ping).statusCode());
        assertEquals(401, post(ping, "Authorization", "Bearer nope").statusCode());
        assertEquals(403, post(ping, "Authorization", "Bearer secret", "Origin", "https://evil.example").statusCode());
    }

    @Test
    void answersTheHandshakeAndToolCalls() throws Exception {
        JsonObject hello = result("""
                {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26"}}""");
        assertEquals("2025-03-26", hello.get("protocolVersion").getAsString());
        assertEquals(202, post("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}", "Authorization", "Bearer secret").statusCode());

        JsonObject guide = result("""
                {"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"guide","arguments":{}}}""");
        assertEquals("hi", guide.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString());

        JsonObject wrong = result("""
                {"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"nope"}}""");
        assertTrue(wrong.get("isError").getAsBoolean());
    }
}
