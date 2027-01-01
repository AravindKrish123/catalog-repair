package com.codewalnut.catalog;
import java.util.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
@Service
public class CatalogService {
    private final MongoTemplate mongo;
    public CatalogService(MongoTemplate mongo) { this.mongo=mongo; }
    public SearchResponse search(String q, String category, int page, int size) {
        String normalizedQuery = q.trim().toLowerCase(Locale.ROOT);
        String normalizedCategory = category.trim();
        if (normalizedQuery.length() > 80) {
            throw badRequest("q must be at most 80 characters");
        }
        if (!normalizedCategory.isEmpty()
                && !Set.of("TOOLS", "OFFICE", "ELECTRONICS").contains(normalizedCategory)) {
            throw badRequest("category must be TOOLS, OFFICE, or ELECTRONICS");
        }
        if (page < 0 || page > 1000) {
            throw badRequest("page must be between 0 and 1000");
        }
        if (size < 1 || size > 100) {
            throw badRequest("size must be between 1 and 100");
        }

        Criteria criteria = Criteria.where("active").is(true);
        if (!normalizedQuery.isEmpty()) {
            criteria.and("nameKey").regex(literalPrefixPattern(normalizedQuery));
        }
        if (!normalizedCategory.isEmpty()) {
            criteria.and("category").is(normalizedCategory);
        }

        Query countQuery = Query.query(criteria);
        long total = mongo.count(countQuery, Product.class);
        Query pageQuery = Query.query(criteria)
            .with(Sort.by(Sort.Order.asc("nameKey"), Sort.Order.asc("_id")))
            .skip((long) page * size)
            .limit(size);
        List<SearchResponse.ProductView> items = mongo.find(pageQuery, Product.class).stream()
            .map(SearchResponse.ProductView::from)
            .toList();
        long totalPages = (total + size - 1L) / size;
        return new SearchResponse(items, page, size, total, totalPages);
    }

    private static String literalPrefixPattern(String value) {
        StringBuilder pattern = new StringBuilder("^");
        for (char character : value.toCharArray()) {
            if ("\\.^$|?*+()[]{}".indexOf(character) >= 0) {
                pattern.append('\\');
            }
            pattern.append(character);
        }
        return pattern.toString();
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    public void setVisibility(String id, boolean active) {
        var result=mongo.updateFirst(Query.query(Criteria.where("_id").is(id)),new Update().set("active",active),Product.class);
        if(result.getMatchedCount()==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Unknown product");
    }
}
