package com.syncdoc.backend.integration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

class Week1SmokeRunner {

    private static final Logger log = LoggerFactory.getLogger(Week1SmokeRunner.class);

    private static final String BASE_URL = System.getProperty(
            "syncdoc.base.url",
            System.getenv().getOrDefault("SYNCDOC_BASE_URL", "http://localhost:8080")
    );
    private static final String FRONTEND_ORIGIN = System.getProperty(
            "syncdoc.frontend.origin",
            System.getenv().getOrDefault("SYNCDOC_FRONTEND_ORIGIN", "http://localhost:5173")
    );
    private static final String TEST_EMAIL = "day5.tester@syncdoc.local";
    private static final String TEST_PASSWORD = "Password@123";

    public static void main(String[] args) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();

        HttpResponse<String> healthRes = client.send(
                HttpRequest.newBuilder().uri(URI.create(BASE_URL + "/api/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        require(healthRes.statusCode() == 200 && healthRes.body().contains("UP"), "Health failed: " + healthRes.statusCode());

        HttpResponse<String> corsRes = client.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(BASE_URL + "/api/docs"))
                        .header("Origin", FRONTEND_ORIGIN)
                        .header("Access-Control-Request-Method", "GET")
                        .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        require(corsRes.statusCode() == 200 || corsRes.statusCode() == 204, "CORS failed: " + corsRes.statusCode());

        String loginBody = mapper.writeValueAsString(Map.of("email", TEST_EMAIL, "password", TEST_PASSWORD));
        HttpResponse<String> loginRes = client.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(BASE_URL + "/api/auth/login"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(loginBody))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        require(loginRes.statusCode() == 200, "Login failed: " + loginRes.statusCode());

        JsonNode loginJson = mapper.readTree(loginRes.body());
        String token = loginJson.hasNonNull("token")
                ? loginJson.get("token").asString()
                : loginJson.path("accessToken").asString();
        require(token != null && !token.isBlank(), "Missing JWT token");

        HttpResponse<String> meRes = client.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(BASE_URL + "/api/auth/me"))
                        .header("Authorization", "Bearer " + token)
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        require(meRes.statusCode() == 200, "/api/auth/me failed: " + meRes.statusCode());

        Map<String, Object> astRoot = Map.of(
                "id", "root",
                "type", "doc",
                "children", List.of(Map.of(
                        "id", "sec-1",
                        "type", "list",
                        "children", List.of(
                                Map.of("id", "li-a", "type", "list_item", "text", "Item A", "children", List.of()),
                                Map.of("id", "li-b", "type", "list_item", "text", "Item B", "children", List.of()),
                                Map.of("id", "li-c", "type", "list_item", "text", "Item C", "children", List.of())
                        )
                ))
        );

        String createBody = mapper.writeValueAsString(Map.of(
                "title", "Day 7 E2E AST Doc",
                "content", mapper.writeValueAsString(astRoot)
        ));
        HttpResponse<String> createRes = client.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(BASE_URL + "/api/docs"))
                        .header("Authorization", "Bearer " + token)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(createBody))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        require(createRes.statusCode() == 200 || createRes.statusCode() == 201, "Create doc failed: " + createRes.statusCode());

        String docId = mapper.readTree(createRes.body()).get("docId").asString();

        HttpResponse<String> getRes = client.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(BASE_URL + "/api/docs/" + docId))
                        .header("Authorization", "Bearer " + token)
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        require(getRes.statusCode() == 200, "Get doc failed: " + getRes.statusCode());
        long version = mapper.readTree(getRes.body()).path("version").asLong(0L);

        String addBody = mapper.writeValueAsString(Map.of(
                "parentId", "sec-1",
                "version", version,
                "block", Map.of("id", "li-d", "type", "list_item", "text", "Item D", "children", List.of())
        ));
        HttpResponse<String> addRes = client.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(BASE_URL + "/api/docs/" + docId + "/blocks"))
                        .header("Authorization", "Bearer " + token)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(addBody))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        require(addRes.statusCode() == 200 || addRes.statusCode() == 201, "Add block failed: " + addRes.statusCode());
        version = mapper.readTree(addRes.body()).path("version").asLong(version + 1);

        String staleBody = mapper.writeValueAsString(Map.of("blockId", "li-d", "version", -1, "text", "Stale edit"));
        HttpResponse<String> conflictRes = client.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(BASE_URL + "/api/docs/" + docId + "/blocks"))
                        .header("Authorization", "Bearer " + token)
                        .header("Content-Type", "application/json")
                        .method("PATCH", HttpRequest.BodyPublishers.ofString(staleBody))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        require(conflictRes.statusCode() == 409, "Expected 409, got: " + conflictRes.statusCode());

        String badBody = mapper.writeValueAsString(Map.of(
                "parentId", "sec-1",
                "version", version,
                "block", Map.of("id", "bad-1", "type", "unsupported_widget", "children", List.of())
        ));
        HttpResponse<String> badRes = client.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(BASE_URL + "/api/docs/" + docId + "/blocks"))
                        .header("Authorization", "Bearer " + token)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(badBody))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        require(badRes.statusCode() == 400, "Expected 400, got: " + badRes.statusCode());

        String delBlockBody = mapper.writeValueAsString(Map.of("blockId", "li-d", "version", version));
        HttpResponse<String> delBlockRes = client.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(BASE_URL + "/api/docs/" + docId + "/blocks"))
                        .header("Authorization", "Bearer " + token)
                        .header("Content-Type", "application/json")
                        .method("DELETE", HttpRequest.BodyPublishers.ofString(delBlockBody))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        require(delBlockRes.statusCode() == 200, "Delete block failed: " + delBlockRes.statusCode());

        HttpResponse<String> delDocRes = client.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(BASE_URL + "/api/docs/" + docId))
                        .header("Authorization", "Bearer " + token)
                        .DELETE()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        require(delDocRes.statusCode() == 200 || delDocRes.statusCode() == 204 || delDocRes.statusCode() == 404 || delDocRes.statusCode() == 405, "Delete doc failed: " + delDocRes.statusCode());

        log.info("WEEK1 SMOKE PASS");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }
}
