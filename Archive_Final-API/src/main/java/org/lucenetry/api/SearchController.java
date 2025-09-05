package org.lucenetry.api;

import org.lucenetry.api.dto.SearchResult;
import org.lucenetry.service.LuceneSearchService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/search")
public class SearchController {
    private final LuceneSearchService searchService;

    public SearchController(LuceneSearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping
    public ResponseEntity<?> search(
            @RequestParam("q") String q,
            @RequestParam(value = "limit", required = false) Integer limit,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "all", defaultValue = "false") boolean all,
            @RequestParam(value = "batch", defaultValue = "1000") int batch,
            @RequestParam(value = "minScore", required = false) Float minScore,
            @RequestParam(value = "status", required = false) String activeStatus,
            @RequestParam(value = "categories", required = false) String categoriesCsv,
            @RequestParam(value = "category_subcategories", required = false) String categorySubcategoriesCsv,
            @RequestParam(value = "reference_names", required = false) String referenceNamesCsv
    ) {
        try {
            List<LuceneSearchService.Result> res;
            int effectiveSize = (size != null) ? size : (limit != null ? limit : 25);
            if (all) {
                res = searchService.searchByNameAll(q, batch, minScore, activeStatus, categoriesCsv, categorySubcategoriesCsv, referenceNamesCsv);
            } else {
                res = searchService.searchByName(q, page, effectiveSize, minScore, activeStatus, categoriesCsv, categorySubcategoriesCsv, referenceNamesCsv);
            }
            List<SearchResult> out = new ArrayList<>(res.size());
            for (LuceneSearchService.Result r : res) {
                Map<String, String> fields = new HashMap<>();
                var d = r.doc;
                for (var f : d.getFields()) {
                    String name = f.name();
                    String val = d.get(name);
                    if (val != null) fields.put(name, val);
                }
                out.add(new SearchResult(r.score, fields));
            }
            return ResponseEntity.ok(out);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body("Search failed: " + e.getMessage());
        }
    }
}
