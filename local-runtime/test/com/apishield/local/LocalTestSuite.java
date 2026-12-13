package com.apishield.local;

import com.apishield.local.GatewayModels.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;

public class LocalTestSuite {

    private static int assertions = 0;

    private static void check(boolean cond, String msg) {
        assertions++;
        if (!cond) throw new AssertionError("Assertion failed: " + msg);
    }

    private static void checkEq(Object expected, Object actual, String msg) {
        assertions++;
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError(msg + " (expected=" + expected + ", actual=" + actual + ")");
        }
    }

    public static void main(String[] args) throws Exception {
        testCidrAndAllowPrecedence();
        testTokenBucketRefillAndLimits();
        testSlidingWindowExpiration();
        testBruteForceAutoBanAndRevocation();
        testLiveHttpEndToEnd();
        System.out.println("ALL LOCAL TESTS PASSED (" + assertions + " assertions)");
    }

    private static void testCidrAndAllowPrecedence() {
        check(SecurityEngine.matchesCidrOrIp("192.168.10.42", "192.168.10.0/24"), "CIDR /24 match");
        check(!SecurityEngine.matchesCidrOrIp("192.168.11.42", "192.168.10.0/24"), "CIDR /24 non-match");

        SecurityEngine sec = new SecurityEngine(5, Duration.ofMinutes(15));
        sec.addIpRule("172.16.0.0/16", "BLOCK", "Block broad range", null);
        sec.addIpRule("172.16.1.10", "ALLOW", "Whitelist partner", null);

        Instant now = Instant.now();
        check(!sec.isIpBlocked("172.16.1.10", now), "ALLOW rule overrides BLOCK rule");
        check(sec.isIpBlocked("172.16.1.99", now), "Other IP in blocked CIDR is denied");
    }

    private static void testTokenBucketRefillAndLimits() {
        RateLimiterEngine rl = new RateLimiterEngine();
        long t0 = 1_000_000L;
        RateDecision d1 = rl.evaluateTokenBucket("k1:/api/orders", 2, 1.0, 1, t0);
        RateDecision d2 = rl.evaluateTokenBucket("k1:/api/orders", 2, 1.0, 1, t0);
        RateDecision d3 = rl.evaluateTokenBucket("k1:/api/orders", 2, 1.0, 1, t0);
        check(d1.allowed() && d1.remaining() == 1, "1st token allowed, 1 left");
        check(d2.allowed() && d2.remaining() == 0, "2nd token allowed, 0 left");
        check(!d3.allowed() && d3.retryAfterSeconds() >= 1, "3rd token blocked with retryAfter >= 1");

        // Advance 1.1s -> 1 token refilled
        RateDecision d4 = rl.evaluateTokenBucket("k1:/api/orders", 2, 1.0, 1, t0 + 1100L);
        check(d4.allowed(), "Token refilled after 1.1s");
    }

    private static void testSlidingWindowExpiration() {
        RateLimiterEngine rl = new RateLimiterEngine();
        long t0 = 2_000_000L;
        check(rl.evaluateSlidingWindow("sw1", 2, 10, t0).allowed(), "SW req 1 allowed");
        check(rl.evaluateSlidingWindow("sw1", 2, 10, t0 + 2000).allowed(), "SW req 2 allowed");
        check(!rl.evaluateSlidingWindow("sw1", 2, 10, t0 + 5000).allowed(), "SW req 3 blocked inside 10s");
        check(rl.evaluateSlidingWindow("sw1", 2, 10, t0 + 10_001).allowed(), "SW req 4 allowed after window expiry");
    }

    private static void testBruteForceAutoBanAndRevocation() {
        SecurityEngine sec = new SecurityEngine(3, Duration.ofMinutes(10));
        Policy pol = sec.createPolicy("std", Algorithm.TOKEN_BUCKET, 10, 60, 10, 1.0);
        var issued = sec.issueApiKey("TestClient", pol, null);
        String rawKey = issued.getValue();

        Instant now = Instant.now();
        check(sec.validateApiKey(rawKey, "10.0.0.1", now).isPresent(), "Issued key validates cleanly");
        check(sec.revokeApiKey(issued.getKey().keyId), "Revoke returns true");
        check(sec.validateApiKey(rawKey, "10.0.0.1", now).isEmpty(), "Revoked key rejected");

        String attackerIp = "203.0.113.55";
        for (int i = 0; i < 3; i++) {
            sec.validateApiKey("wrong", attackerIp, now);
        }
        check(sec.isIpBlocked(attackerIp, now), "Attacker IP auto-banned after 3 failed auths");
    }

    private static void testLiveHttpEndToEnd() throws Exception {
        ApiShieldLocalServer srv = new ApiShieldLocalServer();
        int port = srv.start(0);
        String base = "http://127.0.0.1:" + port;
        HttpClient http = HttpClient.newHttpClient();

        try {
            // 1. Dashboard & Health
            HttpResponse<String> health = http.send(
                HttpRequest.newBuilder(URI.create(base + "/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
            checkEq(200, health.statusCode(), "Health endpoint returns 200");

            HttpResponse<String> dash = http.send(
                HttpRequest.newBuilder(URI.create(base + "/")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
            checkEq(200, dash.statusCode(), "Dashboard HTML returns 200");
            check(dash.body().contains("API Shield Pro"), "Dashboard renders title");
            check(dash.body().contains("lines.join('\\n')"), "Dashboard JS uses valid escaped newline literals");

            // 2. Missing key -> 401
            HttpResponse<String> unauth = http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/products"))
                    .header("X-Forwarded-For", "192.0.2.10").GET().build(),
                HttpResponse.BodyHandlers.ofString());
            checkEq(401, unauth.statusCode(), "Missing key returns 401");

            // 3. Valid key -> 200 OK x10 burst, then 429 on 11th
            String key = srv.getDemoApiKey();
            for (int i = 0; i < 10; i++) {
                HttpResponse<String> ok = http.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/orders"))
                        .header("X-API-Key", key)
                        .header("X-Forwarded-For", "192.0.2.20").GET().build(),
                    HttpResponse.BodyHandlers.ofString());
                checkEq(200, ok.statusCode(), "Burst req " + (i + 1) + " allowed");
            }
            HttpResponse<String> throttled = http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/orders"))
                    .header("X-API-Key", key)
                    .header("X-Forwarded-For", "192.0.2.20").GET().build(),
                HttpResponse.BodyHandlers.ofString());
            checkEq(429, throttled.statusCode(), "11th rapid req throttled with 429");
            check(throttled.headers().firstValue("Retry-After").isPresent(), "429 includes Retry-After");

            // 4. Add IP Block rule via Control Plane -> 403
            HttpResponse<String> addIp = http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/v1/admin/ip-rules"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"cidrOrIp\":\"198.51.100.0/24\",\"ruleType\":\"BLOCK\",\"reason\":\"Test\"}"))
                    .build(),
                HttpResponse.BodyHandlers.ofString());
            checkEq(201, addIp.statusCode(), "Admin IP rule created");

            HttpResponse<String> forbidden = http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/products"))
                    .header("X-API-Key", key)
                    .header("X-Forwarded-For", "198.51.100.42").GET().build(),
                HttpResponse.BodyHandlers.ofString());
            checkEq(403, forbidden.statusCode(), "Blocked CIDR returns 403");

            // 5. Overview metrics reflect events
            HttpResponse<String> ov = http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/v1/admin/overview")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
            checkEq(200, ov.statusCode(), "Overview API returns 200");
            check(ov.body().contains("RATE_LIMIT_EXCEEDED"), "Overview records 429 event");
            check(ov.body().contains("IP_BLOCKED"), "Overview records 403 event");
        } finally {
            srv.stop();
        }
    }
}
