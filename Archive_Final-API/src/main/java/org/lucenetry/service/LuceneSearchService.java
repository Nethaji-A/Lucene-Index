package org.lucenetry.service;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.Term;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.search.*;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.lucenetry.config.AppProperties;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import jakarta.annotation.PreDestroy;

@Service
public class LuceneSearchService {
    private final Analyzer analyzer;
    private final AppProperties props;

    private final AtomicReference<Directory> directoryRef = new AtomicReference<>();
    private final AtomicReference<SearcherManager> managerRef = new AtomicReference<>();
    private final ExecutorService executor;

    public static class Result {
        public final float score;
        public final Document doc;
        public Result(float s, Document d){ this.score = s; this.doc = d; }
    }

    public LuceneSearchService(Analyzer analyzer, AppProperties props) {
        this.analyzer = analyzer;
        this.props = props;
        int threads = props.getSearchThreads();
        if (threads <= 0) {
            threads = Math.max(1, Runtime.getRuntime().availableProcessors() - 1);
        }
        this.executor = Executors.newFixedThreadPool(threads, new NamedThreadFactory("lucene-search"));
    }

    private synchronized void ensureInitialized() throws IOException {
        if (managerRef.get() != null) return;
        var indexPath = props.getIndexPath();
        if (!Files.exists(indexPath)) return; // no index yet
        Directory dir = FSDirectory.open(indexPath);
        if (!DirectoryReader.indexExists(dir)) { dir.close(); return; }
        // Build SearcherManager that creates IndexSearcher with our executor for parallel search
        SearcherManager mgr = new SearcherManager(dir, new SearcherFactory() {
            @Override
            public IndexSearcher newSearcher(IndexReader reader, IndexReader previousReader) throws IOException {
                return new IndexSearcher(reader, executor);
            }
        });
        directoryRef.set(dir);
        managerRef.set(mgr);
    }

    public synchronized void refreshAfterIndexUpdate() {
        SearcherManager mgr = managerRef.get();
        Directory dir = directoryRef.get();
        try {
            if (mgr == null) {
                ensureInitialized();
            } else {
                mgr.maybeRefreshBlocking();
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @PreDestroy
    public void shutdown() {
        try {
            SearcherManager mgr = managerRef.getAndSet(null);
            if (mgr != null) mgr.close();
        } catch (IOException ignore) {}
        Directory dir = directoryRef.getAndSet(null);
        try { if (dir != null) dir.close(); } catch (IOException ignore) {}
        executor.shutdownNow();
    }

    private static class NamedThreadFactory implements ThreadFactory {
        private final String base;
        private final AtomicInteger seq = new AtomicInteger(1);
        NamedThreadFactory(String base) { this.base = base; }
        @Override public Thread newThread(Runnable r) {
            Thread t = new Thread(r, base + "-" + seq.getAndIncrement());
            t.setDaemon(true);
            return t;
        }
    }

    public List<Result> searchByName(String q, int limit, Float minScore, String activeStatusFilter) throws Exception {
        // Backward compatibility: treat limit as page size, page 0
        return searchByName(q, /*page*/0, /*size*/limit, minScore, activeStatusFilter, null, null, null);
    }

    public List<Result> searchByName(String q, int page, int size, Float minScore, String activeStatusFilter,
                                     String categoriesCsv, String categorySubcategoriesCsv, String referenceNamesCsv) throws Exception {
        ensureInitialized();
        SearcherManager mgr = managerRef.get();
        if (mgr == null) return List.of();

        if (page < 0) page = 0;
        if (size <= 0) size = 25;

        QueryParser parser = new QueryParser("sdnname", analyzer);
        Query userQ = parser.parse(QueryParser.escape(q));
        Query finalQ = addFilters(userQ, activeStatusFilter, categoriesCsv, categorySubcategoriesCsv, referenceNamesCsv);
        return doSearchPage(mgr, finalQ, page, size, minScore);
    }

    public List<Result> searchByNameAll(String q, int batchSize, Float minScore, String activeStatusFilter,
                                        String categoriesCsv, String categorySubcategoriesCsv, String referenceNamesCsv) throws Exception {
        ensureInitialized();
        SearcherManager mgr = managerRef.get();
        if (mgr == null) return List.of();

        if (batchSize <= 0) batchSize = 1000;

        QueryParser parser = new QueryParser("sdnname", analyzer);
        Query userQ = parser.parse(QueryParser.escape(q));
        Query finalQ = addFilters(userQ, activeStatusFilter, categoriesCsv, categorySubcategoriesCsv, referenceNamesCsv);
        return doSearchAll(mgr, finalQ, batchSize, minScore);
    }

    private Query addFilters(Query base, String activeStatusFilter, String categoriesCsv,
                             String categorySubcategoriesCsv, String referenceNamesCsv) {
        BooleanQuery.Builder b = new BooleanQuery.Builder();
        b.add(base, BooleanClause.Occur.MUST);
        if (activeStatusFilter != null && !activeStatusFilter.isBlank()) {
            b.add(new TermQuery(new Term("active_status", activeStatusFilter)), BooleanClause.Occur.FILTER);
        }
        addCsvShouldFilter(b, "categories_kw", categoriesCsv);
        addCsvShouldFilter(b, "category_subcategories_kw", categorySubcategoriesCsv);
        addCsvShouldFilter(b, "reference_names_kw", referenceNamesCsv);
        return b.build();
    }

    private void addCsvShouldFilter(BooleanQuery.Builder b, String field, String csv) {
        if (csv == null || csv.isBlank()) return;
        String[] parts = csv.split(",");
        BooleanQuery.Builder any = new BooleanQuery.Builder();
        int count = 0;
        for (String p : parts) {
            String v = p.trim().toLowerCase();
            if (v.isEmpty()) continue;
            any.add(new TermQuery(new Term(field, v)), BooleanClause.Occur.SHOULD);
            count++;
        }
        if (count > 0) b.add(any.build(), BooleanClause.Occur.FILTER);
    }

    private List<Result> doSearchPage(SearcherManager mgr, Query q, int page, int size, Float minScore) throws IOException {
        List<Result> out = new ArrayList<>(Math.min(size, 1000));
        IndexSearcher searcher = null;
        try {
            mgr.maybeRefresh();
            searcher = mgr.acquire();
            ScoreDoc after = null;
            for (int i = 0; i < page; i++) {
                TopDocs td = searcher.searchAfter(after, q, size);
                if (td.scoreDocs.length == 0) {
                    return List.of();
                }
                after = td.scoreDocs[td.scoreDocs.length - 1];
            }

            TopDocs pageDocs = searcher.searchAfter(after, q, size);
            var storedFields = searcher.storedFields();
            for (ScoreDoc sd : pageDocs.scoreDocs) {
                if (minScore != null && sd.score < minScore) continue;
                out.add(new Result(sd.score, storedFields.document(sd.doc)));
            }
            return out;
        } finally {
            if (searcher != null) mgr.release(searcher);
        }
    }

    private List<Result> doSearchAll(SearcherManager mgr, Query q, int batchSize, Float minScore) throws IOException {
        List<Result> out = new ArrayList<>();
        IndexSearcher searcher = null;
        try {
            mgr.maybeRefresh();
            searcher = mgr.acquire();
            ScoreDoc after = null;
            while (true) {
                TopDocs td = searcher.searchAfter(after, q, batchSize);
                if (td.scoreDocs.length == 0) break;
                var storedFields = searcher.storedFields();
                for (ScoreDoc sd : td.scoreDocs) {
                    if (minScore != null && sd.score < minScore) continue;
                    out.add(new Result(sd.score, storedFields.document(sd.doc)));
                }
                after = td.scoreDocs[td.scoreDocs.length - 1];
                // Stop if we reached totalHits
                if (td.scoreDocs.length < batchSize) break;
            }
            return out;
        } finally {
            if (searcher != null) mgr.release(searcher);
        }
    }
}
