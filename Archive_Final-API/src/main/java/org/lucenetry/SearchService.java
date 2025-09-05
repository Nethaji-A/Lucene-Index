package org.lucenetry;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.*;
import org.apache.lucene.search.*;
import org.apache.lucene.search.similarities.BM25Similarity;
import org.apache.lucene.store.FSDirectory;
import org.apache.lucene.util.Version;
import org.apache.lucene.queryparser.classic.QueryParser;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Thread-safe NRT search façade. */
public class SearchService implements Closeable {
    private final IndexWriter writer;
    private final SearcherManager searcherManager;
    private final ControlledRealTimeReopenThread<IndexSearcher> crt;
    private final Analyzer queryAnalyzer;

    public static class Result {
        public final float score;
        public final Document doc;
        Result(float s, Document d){ this.score = s; this.doc = d; }
    }

    public SearchService(Path indexPath, Analyzer queryAnalyzer) throws IOException {
        this.queryAnalyzer = queryAnalyzer;
        IndexWriterConfig iwc = new IndexWriterConfig(queryAnalyzer);
        iwc.setOpenMode(IndexWriterConfig.OpenMode.CREATE_OR_APPEND);
        iwc.setSimilarity(new BM25Similarity());
        iwc.setRAMBufferSizeMB(256); // independent from indexer; this is NRT writer
        this.writer = new IndexWriter(FSDirectory.open(indexPath), iwc);

        this.searcherManager = new SearcherManager(writer, true, true, null);

        // Reopen policy: targetMaxStaleSec, targetMinStaleSec (tune as needed)
        this.crt = new ControlledRealTimeReopenThread<>(writer, searcherManager,
                /*targetMaxStaleSec*/0.5, /*targetMinStaleSec*/0.1);
        this.crt.setDaemon(true);
        this.crt.setName("lucene-crt-reopen");
        this.crt.start();

        // Add shutdown hook for graceful close
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try { close(); } catch (Exception ignore) {}
        }));
    }

    /** Force a refresh (rarely needed if CRT is running). */
    public void refresh() throws IOException {
        searcherManager.maybeRefreshBlocking();
    }

    /** Simple text search on sdnname with optional score cutoff and active_status filter. */
    public List<Result> searchByName(String q, int limit, Float minScore, String activeStatusFilter) throws Exception {
        QueryParser parser = new QueryParser("sdnname", queryAnalyzer);
        Query userQ = parser.parse(QueryParser.escape(q));

        Query finalQ = addStatusFilter(userQ, activeStatusFilter);

        return doSearch(finalQ, limit, minScore);
    }

    public List<Result> searchByName(String q, int limit, Float minScore) throws Exception {
        QueryParser parser = new QueryParser("sdnname", queryAnalyzer);
        Query userQ = parser.parse(QueryParser.escape(q));
        return doSearch(userQ, limit, minScore);
    }


    /** Fuzzy search by edit distance (1 or 2 is practical). */
    public List<Result> fuzzyByName(String q, int maxEdits, int prefixLen, int limit, Float minScore, String activeStatusFilter) throws Exception {
        Term t = new Term("sdnname", q.toLowerCase());
        Query fuzzy = new FuzzyQuery(t, Math.min(2, Math.max(0, maxEdits)),
                Math.max(0, prefixLen), 50, true);

        // Also add a straight term query to boost exact tokens
        BooleanQuery combined = new BooleanQuery.Builder()
                .add(fuzzy, BooleanClause.Occur.SHOULD)
                .add(new TermQuery(t), BooleanClause.Occur.SHOULD)
                .build();

        Query finalQ = addStatusFilter(combined, activeStatusFilter);
        return doSearch(finalQ, limit, minScore);
    }

    /** Autocomplete using the n-gram field. */
    public List<Result> autocomplete(String prefix, int limit, String activeStatusFilter) throws Exception {
        Query ac = new PrefixQuery(new Term("sdnname_autocomplete", prefix.toLowerCase()));
        Query finalQ = addStatusFilter(ac, activeStatusFilter);
        return doSearch(finalQ, limit, null);
    }

    private Query addStatusFilter(Query q, String activeStatusFilter) {
        if (activeStatusFilter == null || activeStatusFilter.isEmpty()) return q;
        Query filter = new TermQuery(new Term("active_status", activeStatusFilter));
        return new BooleanQuery.Builder()
                .add(q, BooleanClause.Occur.MUST)
                .add(filter, BooleanClause.Occur.FILTER)
                .build();
    }

    private List<Result> doSearch(Query q, int limit, Float minScore) throws IOException {
        List<Result> out = new ArrayList<>(Math.min(limit, 1000));
        IndexSearcher searcher = null;
        try {
            searcher = searcherManager.acquire();
            TopDocs td = searcher.search(q, limit);
            var storedFields = searcher.storedFields();
            for (ScoreDoc sd : td.scoreDocs) {
                if (minScore != null && sd.score < minScore) continue;
                out.add(new Result(sd.score, storedFields.document(sd.doc)));
            }
            return out;
        } finally {
            if (searcher != null) searcherManager.release(searcher);
        }
    }

    @Override
    public void close() throws IOException {
        try { crt.interrupt(); } catch (Exception ignore) {}
        try { crt.close(); } catch (Exception ignore) {}
        try { searcherManager.close(); } catch (Exception ignore) {}
        writer.close();
    }
}
