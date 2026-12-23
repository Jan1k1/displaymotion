package org.jan1k.displaymotion.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// the part of MCP a tool server needs, over plain http. the official java sdk wants a whole servlet server
final class McpServer {

    private static final int MAX_BODY = 2 * 1024 * 1024;
    private static final String PROTOCOL = "2025-06-18";

    interface Tools {
        JsonArray list();

        // the content blocks of the answer, an exception becomes an error the agent can read
        JsonArray call(String tool, JsonObject arguments) throws Exception;
    }

    private final HttpServer http;
    private final ExecutorService threads = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "displaymotion-mcp");
        thread.setDaemon(true);
        return thread;
    });
    private final byte[] authorization;
    private final String version;
    private final Tools tools;

    McpServer(int port, String token, String version, Tools tools) throws IOException {
        this.authorization = ("Bearer " + token).getBytes(StandardCharsets.UTF_8);
        this.version = version;
        this.tools = tools;
        http = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 0);
        http.createContext("/mcp", this::handle);
        http.setExecutor(threads);
        http.start();
    }

    int port() {
        return http.getAddress().getPort();
    }

    void stop() {
        http.stop(0);
        threads.shutdownNow();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            // a web page in your browser can reach 127.0.0.1 too, it always says where it comes from
            if (!local(exchange.getRequestHeaders().getFirst("Origin"))) {
                send(exchange, 403, null);
                return;
            }
            String given = exchange.getRequestHeaders().getFirst("Authorization");
            if (given == null || !MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), authorization)) {
                send(exchange, 401, null);
                return;
            }
            if (!exchange.getRequestMethod().equals("POST")) {
                send(exchange, 405, null);
                return;
            }
            byte[] body = exchange.getRequestBody().readNBytes(MAX_BODY + 1);
            if (body.length > MAX_BODY) {
                send(exchange, 413, null);
                return;
            }
            JsonObject request;
            try {
                request = JsonParser.parseString(new String(body, StandardCharsets.UTF_8)).getAsJsonObject();
            } catch (RuntimeException e) {
                send(exchange, 400, error(null, -32700, "that is not a json object"));
                return;
            }
            JsonObject response = answer(request);
            send(exchange, response == null ? 202 : 200, response);
        } finally {
            exchange.close();
        }
    }

    private static boolean local(String origin) {
        if (origin == null) {
            return true;
        }
        try {
            String host = URI.create(origin).getHost();
            return "localhost".equals(host) || "127.0.0.1".equals(host);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private JsonObject answer(JsonObject request) {
        // no id means a notification, nothing to say back
        if (!request.has("id") || !request.has("method")) {
            return null;
        }
        String method = request.get("method").getAsString();
        JsonObject params = request.has("params") ? request.getAsJsonObject("params") : new JsonObject();
        JsonObject result = new JsonObject();
        switch (method) {
            case "initialize" -> {
                result.addProperty("protocolVersion", params.has("protocolVersion") ? params.get("protocolVersion").getAsString() : PROTOCOL);
                JsonObject capabilities = new JsonObject();
                capabilities.add("tools", new JsonObject());
                result.add("capabilities", capabilities);
                JsonObject info = new JsonObject();
                info.addProperty("name", "displaymotion");
                info.addProperty("version", version);
                result.add("serverInfo", info);
                result.addProperty("instructions", "Build animated models in a running Minecraft server. Call guide before the first build.");
            }
            case "ping" -> {
            }
            case "tools/list" -> result.add("tools", tools.list());
            case "tools/call" -> {
                JsonObject arguments = params.has("arguments") ? params.getAsJsonObject("arguments") : new JsonObject();
                try {
                    result.add("content", tools.call(params.get("name").getAsString(), arguments));
                } catch (Exception e) {
                    result.add("content", text(e.getMessage() == null ? e.toString() : e.getMessage()));
                    result.addProperty("isError", true);
                }
            }
            default -> {
                return error(request, -32601, "unknown method " + method);
            }
        }
        JsonObject response = new JsonObject();
        response.addProperty("jsonrpc", "2.0");
        response.add("id", request.get("id"));
        response.add("result", result);
        return response;
    }

    static JsonArray text(String text) {
        JsonObject block = new JsonObject();
        block.addProperty("type", "text");
        block.addProperty("text", text);
        JsonArray content = new JsonArray();
        content.add(block);
        return content;
    }

    private static JsonObject error(JsonObject request, int code, String message) {
        JsonObject response = new JsonObject();
        response.addProperty("jsonrpc", "2.0");
        response.add("id", request == null ? null : request.get("id"));
        JsonObject error = new JsonObject();
        error.addProperty("code", code);
        error.addProperty("message", message);
        response.add("error", error);
        return response;
    }

    private static void send(HttpExchange exchange, int status, JsonObject body) throws IOException {
        if (body == null) {
            exchange.sendResponseHeaders(status, -1);
            return;
        }
        byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }
}
