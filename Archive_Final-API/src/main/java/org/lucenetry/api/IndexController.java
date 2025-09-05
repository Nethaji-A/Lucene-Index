package org.lucenetry.api;

import org.lucenetry.api.dto.IndexRequest;
import org.lucenetry.service.IndexService;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/index")
public class IndexController {
    private final IndexService indexService;

    public IndexController(IndexService indexService) {
        this.indexService = indexService;
    }

    @PostMapping
    public ResponseEntity<?> createIndex(@RequestBody(required = false) @Validated IndexRequest request) {
        if (indexService.isIndexing()) {
            return ResponseEntity.status(409).body("Indexing already in progress");
        }
        try {
            indexService.index(request);
            return ResponseEntity.ok("Indexing complete");
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body("Indexing failed: " + e.getMessage());
        }
    }
}
