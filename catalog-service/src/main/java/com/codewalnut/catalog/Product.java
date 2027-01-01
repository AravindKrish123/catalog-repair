package com.codewalnut.catalog;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;
@CompoundIndexes({
    @CompoundIndex(name = "active_name_key_id", def = "{'active': 1, 'nameKey': 1, '_id': 1}"),
    @CompoundIndex(name = "active_category_name_key_id", def = "{'active': 1, 'category': 1, 'nameKey': 1, '_id': 1}")
})
@Document("products")
public record Product(@Id String id, String name, String nameKey, String category, long priceCents, boolean active) {}
