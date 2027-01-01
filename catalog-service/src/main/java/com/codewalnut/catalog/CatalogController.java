package com.codewalnut.catalog;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
@RestController
@RequestMapping("/api/products")
public class CatalogController {
    private final CatalogService service;
    public CatalogController(CatalogService service) { this.service=service; }
    @GetMapping("/search")
    public SearchResponse search(@RequestParam(defaultValue="") String q,
                                 @RequestParam(defaultValue="") String category,
                                 @RequestParam(defaultValue="0") int page,
                                 @RequestParam(defaultValue="20") int size) {
        return service.search(q,category,page,size);
    }
    @PatchMapping("/{id}/visibility")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void visibility(@PathVariable String id, @RequestBody JsonNode body) {
        if (body == null || !body.isObject() || !body.has("active") || !body.get("active").isBoolean()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "active must be a boolean");
        }
        service.setVisibility(id, body.get("active").booleanValue());
    }
}
