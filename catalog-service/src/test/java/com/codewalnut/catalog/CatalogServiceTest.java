package com.codewalnut.catalog;

import java.util.List;
import java.util.regex.Pattern;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class CatalogServiceTest {
    private MongoTemplate mongo;
    private CatalogService service;

    @BeforeEach
    void setUp() {
        mongo = mock(MongoTemplate.class);
        service = new CatalogService(mongo);
    }

    @Test
    void buildsLiteralNormalizedSortedPagedMongoQuery() {
        Product first = new Product("FIX-005", "A+B Adapter", "a+b adapter", "ELECTRONICS", 7000, true);
        when(mongo.count(any(Query.class), eq(Product.class))).thenReturn(3L);
        when(mongo.find(any(Query.class), eq(Product.class))).thenReturn(List.of(first));

        SearchResponse response = service.search(" A+B ", " ELECTRONICS ", 1, 2);

        assertEquals(1, response.page());
        assertEquals(2, response.size());
        assertEquals(3, response.total());
        assertEquals(2, response.totalPages());
        assertEquals(List.of("FIX-005"), response.items().stream().map(SearchResponse.ProductView::id).toList());

        var queryCaptor = org.mockito.ArgumentCaptor.forClass(Query.class);
        verify(mongo).find(queryCaptor.capture(), eq(Product.class));
        Query pageQuery = queryCaptor.getValue();
        Document filter = pageQuery.getQueryObject();
        assertEquals(true, filter.get("active"));
        assertEquals("ELECTRONICS", filter.get("category"));
        assertEquals("^a\\+b", ((Pattern) filter.get("nameKey")).pattern());
        assertEquals(2, pageQuery.getSkip());
        assertEquals(2, pageQuery.getLimit());
        assertEquals(List.of("nameKey", "_id"), List.copyOf(pageQuery.getSortObject().keySet()));
        verify(mongo, never()).findAll(Product.class);
    }

    @Test
    void rejectsInvalidSearchInputsBeforeDatabaseAccess() {
        assertBadRequest(() -> service.search("x".repeat(81), "", 0, 20));
        assertBadRequest(() -> service.search("", "TO", 0, 20));
        assertBadRequest(() -> service.search("", "", -1, 20));
        assertBadRequest(() -> service.search("", "", 1001, 20));
        assertBadRequest(() -> service.search("", "", 0, 0));
        assertBadRequest(() -> service.search("", "", 0, 101));
        verifyNoInteractions(mongo);
    }

    @Test
    void blankQueryAndCategoryStillRequireActiveProductsAndUsePageZero() {
        when(mongo.count(any(Query.class), eq(Product.class))).thenReturn(0L);
        when(mongo.find(any(Query.class), eq(Product.class))).thenReturn(List.of());

        SearchResponse response = service.search("  ", "  ", 0, 20);

        assertEquals(0, response.total());
        assertEquals(0, response.totalPages());
        assertTrue(response.items().isEmpty());
        var queryCaptor = org.mockito.ArgumentCaptor.forClass(Query.class);
        verify(mongo).count(queryCaptor.capture(), eq(Product.class));
        assertEquals(Document.parse("{\"active\": true}"), queryCaptor.getValue().getQueryObject());
    }

    private static void assertBadRequest(Runnable action) {
        ResponseStatusException error = assertThrows(ResponseStatusException.class, action::run);
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
    }
}
