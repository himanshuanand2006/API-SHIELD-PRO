package com.apishield.local;

import com.apishield.local.GatewayModels.*;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

public class ApiShieldLocalServer {

    private final SecurityEngine security;
    private final RateLimiterEngine rateLimiter;
    private final String demoApiKey;
    private final String demoKeyPrefix;
    private HttpServer server;

    public ApiShieldLocalServer() {
        this.security = new SecurityEngine(10, Duration.ofMinutes(15));
        this.rateLimiter = new RateLimiterEngine();

        Policy catalogPolicy = security.createPolicy(
            "standard-catalog", Algorithm.TOKEN_BUCKET, 60, 60, 10, 2.0);
        security.createPolicy(
            "checkout-strict", Algorithm.SLIDING_WINDOW, 5, 60, 5, 1.0);
        var demoEntry = security.issueApiKey("E-Commerce Demo Storefront", catalogPolicy, null);
        this.demoApiKey = demoEntry.getValue();
        this.demoKeyPrefix = demoEntry.getKey().keyPrefix;
    }

    public SecurityEngine getSecurity() { return security; }
    public RateLimiterEngine getRateLimiter() { return rateLimiter; }
    public String getDemoApiKey() { return demoApiKey; }
    public String getDemoKeyPrefix() { return demoKeyPrefix; }

    public int start(int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress(port), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", this::handleRequest);
        server.start();
        return server.getAddress().getPort();
    }

    public void stop() {
        if (server != null) server.stop(0);
    }

    private void handleRequest(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        String method = ex.getRequestMethod();

        if ("/".equals(path) || "/dashboard".equals(path)) {
            sendHtml(ex, 200, DashboardHtml.html(demoApiKey, demoKeyPrefix));
            return;
        }
        if ("/actuator/health".equals(path) || "/health".equals(path)) {
            sendJson(ex, 200, "{\"status\":\"UP\",\"runtime\":\"local-jdk\"}");
            return;
        }
        if (path.startsWith("/api/v1/admin")) {
            handleAdmin(ex, path, method);
            return;
        }
        if (path.startsWith("/api/")) {
            handleGatewayApi(ex, path, method);
            return;
        }
        sendJson(ex, 404, "{\"status\":404,\"error\":\"Route not found\"}");
    }

    private void handleGatewayApi(HttpExchange ex, String path, String method) throws IOException {
        long startNs = System.nanoTime();
        Instant now = Instant.now();
        String clientIp = extractClientIp(ex);

        // Stage 1: IP Restriction Check
        if (security.isIpBlocked(clientIp, now)) {
            security.recordSecurityEvent(clientIp, method, path, "IP_BLOCKED", 403, "ip-restriction");
            security.recordRequestLog(clientIp, method, path, 403, elapsedMs(startNs), "BLOCK");
            sendJson(ex, 403, "{\"status\":403,\"error\":\"Access denied by IP restriction policy.\"}");
            return;
        }

        // Stage 2: SHA-256 API Key Authentication
        String rawKey = ex.getRequestHeaders().getFirst("X-API-Key");
        Optional<ApiKeyRecord> keyOpt = security.validateApiKey(rawKey, clientIp, now);
        if (keyOpt.isEmpty()) {
            security.recordSecurityEvent(clientIp, method, path, "INVALID_API_KEY", 401, "api-key-auth");
            security.recordRequestLog(clientIp, method, path, 401, elapsedMs(startNs), "BLOCK");
            sendJson(ex, 401, "{\"status\":401,\"error\":\"Missing, expired, or invalid API key.\"}");
            return;
        }

        // Stage 3: Rate Limiting Evaluation
        ApiKeyRecord rec = keyOpt.get();
        String scope = rec.keyPrefix + ":" + path;
        RateDecision decision = rateLimiter.evaluate(scope, rec.policy, System.currentTimeMillis());
        ex.getResponseHeaders().set("X-RateLimit-Remaining", String.valueOf(decision.remaining()));

        if (!decision.allowed()) {
            ex.getResponseHeaders().set("Retry-After", String.valueOf(decision.retryAfterSeconds()));
            security.recordSecurityEvent(clientIp, method, path,
                "RATE_LIMIT_EXCEEDED", 429, rec.policy.policyName);
            security.recordRequestLog(clientIp, method, path, 429, elapsedMs(startNs), "BLOCK");
            sendJson(ex, 429, "{\"status\":429,\"error\":\"Rate limit exceeded. Retry after "
                + decision.retryAfterSeconds() + "s.\"}");
            return;
        }

        // Stage 4: Forward to Upstream E-Commerce Simulator
        String upstreamBody = routeUpstream(path);
        security.recordRequestLog(clientIp, method, path, 200, elapsedMs(startNs), "ALLOW");
        sendJson(ex, 200, upstreamBody);
    }

    private String routeUpstream(String path) {
        if (path.startsWith("/api/products")) {
            return "{\"service\":\"catalog\",\"items\":[{\"id\":\"SKU-101\",\"name\":\"Mechanical Keyboard\",\"price\":79.99},{\"id\":\"SKU-102\",\"name\":\"USB-C Hub\",\"price\":34.50}]}";
        }
        if (path.startsWith("/api/orders")) {
            return "{\"service\":\"orders\",\"orderId\":\"ORD-2026-8841\",\"status\":\"CONFIRMED\"}";
        }
        if (path.startsWith("/api/payments")) {
            return "{\"service\":\"payments\",\"transactionId\":\"TXN-99301\",\"state\":\"AUTHORIZED\"}";
        }
        return "{\"service\":\"upstream\",\"path\":\"" + JsonMini.esc(path) + "\",\"status\":\"OK\"}";
    }

    private void handleAdmin(HttpExchange ex, String path, String method) throws IOException {
        try {
            handleAdminUnsafe(ex, path, method);
        } catch (SecurityEngine.DuplicateException dup) {
            sendJson(ex, 409, "{\"status\":409,\"error\":\"" + JsonMini.esc(dup.getMessage()) + "\"}");
        } catch (SecurityEngine.NotFoundException nf) {
            sendJson(ex, 404, "{\"status\":404,\"error\":\"" + JsonMini.esc(nf.getMessage()) + "\"}");
        } catch (IllegalArgumentException bad) {
            sendJson(ex, 400, "{\"status\":400,\"error\":\"" + JsonMini.esc(bad.getMessage()) + "\"}");
        } catch (Exception err) {
            sendJson(ex, 500, "{\"status\":500,\"error\":\"Unexpected local runtime error.\"}");
        }
    }

    private void handleAdminUnsafe(HttpExchange ex, String path, String method) throws IOException {
        if ("/api/v1/admin/overview".equals(path) && "GET".equals(method)) {
            long allowed = security.totalAllowed.get();
            long blocked = security.totalBlocked.get();
            long activeKeys = security.apiKeys.stream().filter(k -> "ACTIVE".equals(k.status)).count();
            long activePolicies = security.policies.stream().filter(p -> p.active).count();
            String json = "{"
                + "\"totalRequests\":" + (allowed + blocked) + ","
                + "\"allowedRequests\":" + allowed + ","
                + "\"blockedRequests\":" + blocked + ","
                + "\"activeApiKeys\":" + activeKeys + ","
                + "\"activePolicies\":" + activePolicies + ","
                + "\"recentEvents\":" + eventsJson() + ","
                + "\"recentLogs\":" + logsJson()
                + "}";
            sendJson(ex, 200, json);
            return;
        }
        if ("/api/v1/admin/policies".equals(path)) {
            if ("GET".equals(method)) {
                String body = security.policies.stream().map(p ->
                    "{\"policyId\":\"" + p.policyId + "\",\"policyName\":\"" + JsonMini.esc(p.policyName)
                    + "\",\"algorithm\":\"" + p.algorithm + "\",\"maxRequests\":" + p.maxRequests
                    + ",\"windowSeconds\":" + p.windowSeconds + ",\"burstCapacity\":" + p.burstCapacity
                    + ",\"refillRate\":" + p.refillRate + ",\"active\":" + p.active + "}"
                ).collect(Collectors.joining(",", "[", "]"));
                sendJson(ex, 200, body);
                return;
            }
            if ("POST".equals(method)) {
                Map<String, String> m = JsonMini.parseFlatObject(readBody(ex));
                String algoRaw = m.getOrDefault("algorithm", "TOKEN_BUCKET").trim().toUpperCase();
                Algorithm algo;
                try {
                    algo = Algorithm.valueOf(algoRaw);
                } catch (IllegalArgumentException exAlgo) {
                    throw new IllegalArgumentException("Unsupported algorithm. Use TOKEN_BUCKET or SLIDING_WINDOW.");
                }
                Policy p = security.createPolicy(
                    m.getOrDefault("policyName", ""),
                    algo,
                    parsePositiveInt(m.get("maxRequests"), "maxRequests"),
                    parsePositiveInt(m.get("windowSeconds"), "windowSeconds"),
                    parsePositiveInt(m.get("burstCapacity"), "burstCapacity"),
                    parsePositiveDouble(m.get("refillRate"), "refillRate")
                );
                sendJson(ex, 201, "{\"policyId\":\"" + p.policyId + "\",\"policyName\":\"" + JsonMini.esc(p.policyName) + "\"}");
                return;
            }
        }
        if ("/api/v1/admin/keys".equals(path)) {
            if ("GET".equals(method)) {
                String body = security.apiKeys.stream().map(k ->
                    "{\"keyId\":\"" + k.keyId + "\",\"keyPrefix\":\"" + JsonMini.esc(k.keyPrefix)
                    + "\",\"clientName\":\"" + JsonMini.esc(k.clientName) + "\",\"policyName\":\""
                    + JsonMini.esc(k.policy.policyName) + "\",\"status\":\"" + k.status + "\"}"
                ).collect(Collectors.joining(",", "[", "]"));
                sendJson(ex, 200, body);
                return;
            }
            if ("POST".equals(method)) {
                Map<String, String> m = JsonMini.parseFlatObject(readBody(ex));
                String pid = m.get("policyId");
                if (pid == null || pid.isBlank()) {
                    throw new IllegalArgumentException("policyId is required.");
                }
                Policy target = security.policies.stream()
                    .filter(p -> p.policyId.equals(pid.trim())).findFirst()
                    .orElseThrow(() -> new SecurityEngine.NotFoundException("Rate-limit policy not found: " + pid));
                var issued = security.issueApiKey(m.getOrDefault("clientName", ""), target, null);
                sendJson(ex, 201, "{\"keyId\":\"" + issued.getKey().keyId
                    + "\",\"keyPrefix\":\"" + JsonMini.esc(issued.getKey().keyPrefix)
                    + "\",\"rawApiKey\":\"" + issued.getValue() + "\"}");
                return;
            }
        }
        if (path.startsWith("/api/v1/admin/keys/") && "DELETE".equals(method)) {
            String keyId = path.substring("/api/v1/admin/keys/".length()).trim();
            if (!security.revokeApiKey(keyId)) {
                throw new SecurityEngine.NotFoundException("API key not found: " + keyId);
            }
            ex.sendResponseHeaders(204, -1);
            ex.close();
            return;
        }
        if ("/api/v1/admin/ip-rules".equals(path)) {
            if ("GET".equals(method)) {
                String body = security.ipRules.stream().map(r ->
                    "{\"ruleId\":\"" + r.ruleId + "\",\"cidrOrIp\":\"" + JsonMini.esc(r.cidrOrIp)
                    + "\",\"ruleType\":\"" + r.ruleType + "\",\"reason\":\"" + JsonMini.esc(r.reason) + "\"}"
                ).collect(Collectors.joining(",", "[", "]"));
                sendJson(ex, 200, body);
                return;
            }
            if ("POST".equals(method)) {
                Map<String, String> m = JsonMini.parseFlatObject(readBody(ex));
                IpRule r = security.addIpRule(
                    m.getOrDefault("cidrOrIp", ""),
                    m.getOrDefault("ruleType", "BLOCK"),
                    m.getOrDefault("reason", ""), null);
                sendJson(ex, 201, "{\"ruleId\":\"" + r.ruleId + "\",\"cidrOrIp\":\"" + JsonMini.esc(r.cidrOrIp)
                    + "\",\"ruleType\":\"" + r.ruleType + "\"}");
                return;
            }
        }
        if (path.startsWith("/api/v1/admin/ip-rules/") && "DELETE".equals(method)) {
            String id = path.substring("/api/v1/admin/ip-rules/".length()).trim();
            if (!security.deleteIpRule(id)) {
                throw new SecurityEngine.NotFoundException("IP rule not found: " + id);
            }
            ex.sendResponseHeaders(204, -1);
            ex.close();
            return;
        }
        if ("/api/v1/admin/reset-demo".equals(path) && "POST".equals(method)) {
            security.tempIpBans.clear();
            security.authFailures.clear();
            rateLimiter.resetAll();
            sendJson(ex, 200, "{\"reset\":true}");
            return;
        }
        sendJson(ex, 404, "{\"status\":404,\"error\":\"Unknown admin endpoint\"}");
    }

    private static int parsePositiveInt(String val, String field) {
        if (val == null || val.isBlank()) {
            throw new IllegalArgumentException(field + " is required.");
        }
        try {
            return Integer.parseInt(val.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(field + " must be a whole number.");
        }
    }

    private static double parsePositiveDouble(String val, String field) {
        if (val == null || val.isBlank()) {
            throw new IllegalArgumentException(field + " is required.");
        }
        try {
            return Double.parseDouble(val.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(field + " must be numeric.");
        }
    }

    private String eventsJson() {
        return security.securityEvents.stream().limit(30).map(e ->
            "{\"eventId\":" + e.eventId() + ",\"clientIp\":\"" + JsonMini.esc(e.clientIp())
            + "\",\"httpMethod\":\"" + e.httpMethod() + "\",\"requestPath\":\"" + JsonMini.esc(e.requestPath())
            + "\",\"eventType\":\"" + e.eventType() + "\",\"statusCode\":" + e.statusCode()
            + ",\"ruleTriggered\":\"" + JsonMini.esc(e.ruleTriggered())
            + "\",\"detectedAt\":\"" + e.detectedAt() + "\"}"
        ).collect(Collectors.joining(",", "[", "]"));
    }

    private String logsJson() {
        return security.requestLogs.stream().limit(40).map(l ->
            "{\"logId\":" + l.logId() + ",\"clientIp\":\"" + JsonMini.esc(l.clientIp())
            + "\",\"httpMethod\":\"" + l.httpMethod() + "\",\"requestPath\":\"" + JsonMini.esc(l.requestPath())
            + "\",\"statusCode\":" + l.statusCode() + ",\"latencyMs\":" + l.latencyMs()
            + ",\"rateDecision\":\"" + l.rateDecision() + "\",\"loggedAt\":\"" + l.loggedAt() + "\"}"
        ).collect(Collectors.joining(",", "[", "]"));
    }

    private String extractClientIp(HttpExchange ex) {
        String xff = ex.getRequestHeaders().getFirst("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) return xff.split(",")[0].trim();
        return ex.getRemoteAddress().getAddress().getHostAddress();
    }

    private static long elapsedMs(long startNs) {
        return Math.max(0, (System.nanoTime() - startNs) / 1_000_000L);
    }

    private static String readBody(HttpExchange ex) throws IOException {
        return new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    private static void sendJson(HttpExchange ex, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
    }

    private static void sendHtml(HttpExchange ex, int status, String html) throws IOException {
        byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "text/html; charset=UTF-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
    }

    public static void main(String[] args) throws Exception {
        int port = 8080;
        for (String a : args) {
            if (a.startsWith("--port=")) port = Integer.parseInt(a.substring(7));
        }
        ApiShieldLocalServer app = new ApiShieldLocalServer();
        int boundPort = app.start(port);
        System.out.println("=============================================================");
        System.out.println("API Shield Pro Local Runtime running on http://localhost:" + boundPort);
        System.out.println("Web Dashboard : http://localhost:" + boundPort + "/");
        System.out.println("Demo Key Prefix : " + app.getDemoKeyPrefix() + "... (SHA-256 hashed)");
        System.out.println("Test Endpoint : GET http://localhost:" + boundPort + "/api/products");
        System.out.println("=============================================================");
        Thread.currentThread().join();
    }
}
