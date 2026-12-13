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
            // 1. Dashboard & Health (verify demo prefix shown without raw key in visible text)
            HttpResponse<String> health = http.send(
                HttpRequest.newBuilder(URI.create(base + "/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
            checkEq(200, health.statusCode(), "Health endpoint returns 200");

            HttpResponse<String> dash = http.send(
                HttpRequest.newBuilder(URI.create(base + "/")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
            checkEq(200, dash.statusCode(), "Dashboard HTML returns 200");
            check(dash.body().contains("API Shield Pro"), "Dashboard renders title");
            check(dash.body().contains(srv.getDemoKeyPrefix() + "..."), "Sidebar renders demo prefix");
            check(dash.body().contains("lines.join('\\n')"), "Dashboard JS uses valid escaped newline literals");
            check(dash.body().contains("loadNewKeyIntoTester"), "Dashboard supports testing issued keys");

            // 2. Missing & Invalid keys -> 401
            HttpResponse<String> unauth = http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/products"))
                    .header("X-Forwarded-For", "192.0.2.10").GET().build(),
                HttpResponse.BodyHandlers.ofString());
            checkEq(401, unauth.statusCode(), "Missing key returns 401");

            // 3. Valid startup demo key -> 200 OK x10 burst, then 429 on 11th + reset recovery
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

            // Reset demo clears rate-limit buckets -> 200 again
            HttpResponse<String> resetRes = http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/v1/admin/reset-demo"))
                    .POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString());
            checkEq(200, resetRes.statusCode(), "Reset demo returns 200");
            HttpResponse<String> recovered = http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/orders"))
                    .header("X-API-Key", key)
                    .header("X-Forwarded-For", "192.0.2.20").GET().build(),
                HttpResponse.BodyHandlers.ofString());
            checkEq(200, recovered.statusCode(), "Recovered request allowed after reset-demo");

            // 4. Policy validation + SLIDING_WINDOW creation & enforcement
            HttpResponse<String> dupPol = http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/v1/admin/policies"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"policyName\":\"standard-catalog\",\"algorithm\":\"TOKEN_BUCKET\",\"maxRequests\":10,\"windowSeconds\":60,\"burstCapacity\":10,\"refillRate\":2}"))
                    .build(),
                HttpResponse.BodyHandlers.ofString());
            checkEq(409, dupPol.statusCode(), "Duplicate policy returns 409");

            HttpResponse<String> badPol = http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/v1/admin/policies"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"policyName\":\"\",\"algorithm\":\"TOKEN_BUCKET\",\"maxRequests\":0,\"windowSeconds\":60,\"burstCapacity\":10,\"refillRate\":2}"))
                    .build(),
                HttpResponse.BodyHandlers.ofString());
            checkEq(400, badPol.statusCode(), "Invalid policy returns 400");

            HttpResponse<String> swPolRes = http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/v1/admin/policies"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"policyName\":\"strict-local-sw\",\"algorithm\":\"SLIDING_WINDOW\",\"maxRequests\":2,\"windowSeconds\":60,\"burstCapacity\":2,\"refillRate\":1}"))
                    .build(),
                HttpResponse.BodyHandlers.ofString());
            checkEq(201, swPolRes.statusCode(), "Sliding window policy created");
            String swPolicyId = JsonMini.parseFlatObject(swPolRes.body()).get("policyId");

            // 5. Issue new API key against strict policy, authenticate, hit 429, then revoke -> 401
            HttpResponse<String> issueRes = http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/v1/admin/keys"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"clientName\":\"Checkout Test App\",\"policyId\":\"" + swPolicyId + "\"}"))
                    .build(),
                HttpResponse.BodyHandlers.ofString());
            checkEq(201, issueRes.statusCode(), "New API key issued");
            var issuedMap = JsonMini.parseFlatObject(issueRes.body());
            String issuedId = issuedMap.get("keyId");
            String issuedRaw = issuedMap.get("rawApiKey");
            check(issuedRaw != null && issuedRaw.startsWith("asp_live_"), "Issued key has valid prefix");

            checkEq(200, http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/payments"))
                    .header("X-API-Key", issuedRaw)
                    .header("X-Forwarded-For", "192.0.2.30").GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode(), "Issued key req 1 -> 200");
            checkEq(200, http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/payments"))
                    .header("X-API-Key", issuedRaw)
                    .header("X-Forwarded-For", "192.0.2.30").GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode(), "Issued key req 2 -> 200");
            checkEq(429, http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/payments"))
                    .header("X-API-Key", issuedRaw)
                    .header("X-Forwarded-For", "192.0.2.30").GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode(), "Issued key req 3 -> 429");

            HttpResponse<String> revokeRes = http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/v1/admin/keys/" + issuedId)).DELETE().build(),
                HttpResponse.BodyHandlers.ofString());
            checkEq(204, revokeRes.statusCode(), "Revoking issued key returns 204");
            checkEq(401, http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/products"))
                    .header("X-API-Key", issuedRaw)
                    .header("X-Forwarded-For", "192.0.2.30").GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode(), "Revoked key immediately returns 401");

            // 6. IP Block + Allow precedence + Bad CIDR rejection + Delete
            checkEq(400, http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/v1/admin/ip-rules"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"cidrOrIp\":\"999.999.1.1/40\",\"ruleType\":\"BLOCK\"}"))
                    .build(),
                HttpResponse.BodyHandlers.ofString()).statusCode(), "Invalid CIDR rejected with 400");

            HttpResponse<String> addIp = http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/v1/admin/ip-rules"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"cidrOrIp\":\"198.51.100.0/24\",\"ruleType\":\"BLOCK\",\"reason\":\"Test\"}"))
                    .build(),
                HttpResponse.BodyHandlers.ofString());
            checkEq(201, addIp.statusCode(), "Admin IP block rule created");
            String blockRuleId = JsonMini.parseFlatObject(addIp.body()).get("ruleId");

            HttpResponse<String> allowIp = http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/v1/admin/ip-rules"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"cidrOrIp\":\"198.51.100.10\",\"ruleType\":\"ALLOW\",\"reason\":\"Trusted IP\"}"))
                    .build(),
                HttpResponse.BodyHandlers.ofString());
            checkEq(201, allowIp.statusCode(), "Admin IP allow rule created");
            String allowRuleId = JsonMini.parseFlatObject(allowIp.body()).get("ruleId");

            checkEq(403, http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/products"))
                    .header("X-API-Key", key)
                    .header("X-Forwarded-For", "198.51.100.42").GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode(), "Blocked CIDR returns 403");

            checkEq(200, http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/products"))
                    .header("X-API-Key", key)
                    .header("X-Forwarded-For", "198.51.100.10").GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode(), "Allowlisted IP overrides block CIDR with 200");

            checkEq(204, http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/v1/admin/ip-rules/" + blockRuleId)).DELETE().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode(), "Delete block rule returns 204");
            checkEq(204, http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/v1/admin/ip-rules/" + allowRuleId)).DELETE().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode(), "Delete allow rule returns 204");

            // 7. Overview telemetry & audit logs reflect exact counts and events
            HttpResponse<String> ov = http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/v1/admin/overview")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
            checkEq(200, ov.statusCode(), "Overview API returns 200");
            check(ov.body().contains("RATE_LIMIT_EXCEEDED"), "Overview records 429 event");
            check(ov.body().contains("IP_BLOCKED"), "Overview records 403 event");
            check(ov.body().contains("INVALID_API_KEY"), "Overview records 401 event");
            var ovMap = JsonMini.parseFlatObject(ov.body());
            long tot = Long.parseLong(ovMap.get("totalRequests"));
            long all = Long.parseLong(ovMap.get("allowedRequests"));
            long blk = Long.parseLong(ovMap.get("blockedRequests"));
            checkEq(tot, all + blk, "Telemetry total equals allowed + blocked");
            checkEq(14L, all, "Exact allowed count (10+1+2+1)");
            checkEq(5L, blk, "Exact blocked count (401+429+429+401+403)");
        } finally {
            srv.stop();
        }
    }
}
