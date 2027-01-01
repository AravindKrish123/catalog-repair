package com.codewalnut.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.util.UriComponentsBuilder;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CatalogApiIntegrationTest {
    private static final String SECRET = "catalog-integration-test-secret-32-bytes";
    private static final String WRONG_SECRET = "other-integration-test-secret-32bytes";
    private static final List<String> IDS = List.of(
        "IT-FIX-001", "IT-FIX-002", "IT-FIX-003", "IT-FIX-004",
        "IT-FIX-005", "IT-FIX-006", "IT-FIX-007"
    );

    @Container
    static final MongoDBContainer mongo = new MongoDBContainer(DockerImageName.parse("mongo:7.0"));

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.mongodb.uri", mongo::getReplicaSetUrl);
        registry.add("app.jwt-secret", () -> SECRET);
    }

    @LocalServerPort
    private int port;
    @Autowired private TestRestTemplate http;
    @Autowired private MongoTemplate mongoTemplate;

    @BeforeEach
    void seedProducts() {
        mongoTemplate.remove(Query.query(Criteria.where("_id").in(IDS)), Product.class);
        mongoTemplate.insertAll(List.of(
            product("IT-FIX-001", "Alpha Drill", "TOOLS", 10000, true),
            product("IT-FIX-002", "Alpha Drill", "TOOLS", 12000, true),
            product("IT-FIX-003", "Alpha Driver", "TOOLS", 9000, true),
            product("IT-FIX-004", "Alpha Hidden", "TOOLS", 5000, false),
            product("IT-FIX-005", "A+B Adapter", "ELECTRONICS", 7000, true),
            product("IT-FIX-006", "AB Adapter", "ELECTRONICS", 6000, true),
            product("IT-FIX-007", "Alpha Notebook", "OFFICE", 1300, true)
        ));
    }

    @Test
    void searchAppliesLiteralFiltersStableOrderingAndZeroBasedPagination() {
        ResponseEntity<JsonNode> page0 = search(" ALPHA ", "TOOLS", 0, 2, token("VIEWER"));
        assertEquals(HttpStatus.OK, page0.getStatusCode());
        assertEquals(3, page0.getBody().path("total").asInt());
        assertEquals(2, page0.getBody().path("totalPages").asInt());
        assertEquals("IT-FIX-001", page0.getBody().path("items").get(0).path("id").asText());
        assertEquals("IT-FIX-002", page0.getBody().path("items").get(1).path("id").asText());

        JsonNode page1 = search("alpha", "TOOLS", 1, 2, token("VIEWER")).getBody();
        assertEquals("IT-FIX-003", page1.path("items").get(0).path("id").asText());
        JsonNode emptyPage = search("alpha", "TOOLS", 2, 2, token("ADMIN")).getBody();
        assertEquals(0, emptyPage.path("items").size());
        assertEquals(3, emptyPage.path("total").asInt());
    }

    @Test
    void treatsRegexCharactersLiterallyAndCombinesExactCategory() {
        JsonNode plusResults = search("A+B", "", 0, 20, token("VIEWER")).getBody();
        assertEquals(1, plusResults.path("total").asInt());
        assertEquals("IT-FIX-005", plusResults.path("items").get(0).path("id").asText());
        assertEquals(0, search(".*", "", 0, 20, token("VIEWER")).getBody().path("total").asInt());

        JsonNode office = search("alpha", "OFFICE", 0, 20, token("VIEWER")).getBody();
        assertEquals(1, office.path("total").asInt());
        assertEquals("IT-FIX-007", office.path("items").get(0).path("id").asText());
        assertEquals(HttpStatus.BAD_REQUEST, search("alpha", "TO", 0, 20, token("VIEWER")).getStatusCode());
    }

    @Test
    void validatesBoundsAndRejectsMalformedQueryParameters() {
        String auth = token("VIEWER");
        assertEquals(HttpStatus.BAD_REQUEST, rawSearch("?page=-1", auth).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, rawSearch("?page=1001", auth).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, rawSearch("?size=0", auth).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, rawSearch("?size=101", auth).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, rawSearch("?size=invalid", auth).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, rawSearch("?q=" + "x".repeat(81), auth).getStatusCode());
    }

    @Test
    void enforcesTokenValidityAndAdminOnlyVisibilityChanges() {
        assertEquals(HttpStatus.UNAUTHORIZED, rawSearch("", null).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, rawSearch("", "not-a-jwt").getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, rawSearch("", token("VIEWER", WRONG_SECRET, false)).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, rawSearch("", token("VIEWER", SECRET, true)).getStatusCode());

        assertEquals(HttpStatus.FORBIDDEN, visibility("IT-FIX-001", false, token("VIEWER")).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, visibilityBody("IT-FIX-001", "{}", token("ADMIN")).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, visibilityBody("IT-FIX-001", "{\"active\":null}", token("ADMIN")).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, visibilityBody("IT-FIX-001", "{\"active\":\"false\"}", token("ADMIN")).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, visibilityBody("IT-FIX-001", "{\"active\":0}", token("ADMIN")).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, visibility("missing", false, token("ADMIN")).getStatusCode());
        assertEquals(HttpStatus.NO_CONTENT, visibility("IT-FIX-001", false, token("ADMIN")).getStatusCode());
        assertEquals(2, search("alpha", "TOOLS", 0, 20, token("VIEWER"))
            .getBody().path("total").asInt());
        assertEquals(HttpStatus.NO_CONTENT, visibility("IT-FIX-001", true, token("ADMIN")).getStatusCode());
        assertEquals(3, search("alpha", "TOOLS", 0, 20, token("VIEWER"))
            .getBody().path("total").asInt());
    }

    private ResponseEntity<JsonNode> search(String q, String category, int page, int size, String bearer) {
        URI uri = UriComponentsBuilder.fromUriString(base() + "/api/products/search")
            .queryParam("q", q).queryParam("category", category)
            .queryParam("page", page).queryParam("size", size).build().encode().toUri();
        return http.exchange(uri, HttpMethod.GET, new HttpEntity<>(headers(bearer)), JsonNode.class);
    }

    private ResponseEntity<JsonNode> rawSearch(String query, String bearer) {
        URI uri = URI.create(base() + "/api/products/search" + query);
        return http.exchange(uri, HttpMethod.GET, new HttpEntity<>(headers(bearer)), JsonNode.class);
    }

    private ResponseEntity<Void> visibility(String id, boolean active, String bearer) {
        return visibilityBody(id, "{\"active\":" + active + "}", bearer);
    }

    private ResponseEntity<Void> visibilityBody(String id, String body, String bearer) {
        HttpHeaders headers = headers(bearer);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return http.exchange(base() + "/api/products/" + id + "/visibility", HttpMethod.PATCH,
            new HttpEntity<>(body, headers), Void.class);
    }

    private HttpHeaders headers(String bearer) {
        HttpHeaders headers = new HttpHeaders();
        if (bearer != null) headers.setBearerAuth(bearer);
        return headers;
    }

    private String base() {
        return "http://localhost:" + port;
    }

    private static Product product(String id, String name, String category, long price, boolean active) {
        return new Product(id, name, name.toLowerCase(java.util.Locale.ROOT), category, price, active);
    }

    private static String token(String role) {
        return token(role, SECRET, false);
    }

    private static String token(String role, String signingSecret, boolean expired) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
            .issuer("codewalnut-catalog")
            .subject("integration-test")
            .issuedAt(expired ? now.minusSeconds(3600) : now)
            .expiresAt(expired ? now.minusSeconds(60) : now.plusSeconds(600))
            .claim("roles", List.of(role))
            .build();
        JwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<>(
            signingSecret.getBytes(StandardCharsets.UTF_8)));
        return encoder.encode(JwtEncoderParameters.from(
            JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }
}
