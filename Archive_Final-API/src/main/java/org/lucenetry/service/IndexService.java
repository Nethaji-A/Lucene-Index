package org.lucenetry.service;

import org.lucenetry.IndexSanctions;
import org.lucenetry.api.dto.IndexRequest;
import org.lucenetry.config.AppProperties;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class IndexService {
    private final AppProperties props;
    private final LuceneSearchService searchService;
    private final AtomicBoolean indexing = new AtomicBoolean(false);

    public IndexService(AppProperties props, LuceneSearchService searchService) {
        this.props = props;
        this.searchService = searchService;
    }

    public boolean isIndexing() {
        return indexing.get();
    }

    public void index(IndexRequest request) throws Exception {
        if (!indexing.compareAndSet(false, true)) {
            throw new IllegalStateException("Indexing already in progress");
        }
        try {
            IndexSanctions.Config cfg = buildConfig(request);
            IndexSanctions.run(cfg);
            // Ensure search layer opens/refreshes readers after new commit
            searchService.refreshAfterIndexUpdate();
        } finally {
            indexing.set(false);
        }
    }

    private IndexSanctions.Config buildConfig(IndexRequest request) {
        IndexSanctions.Config cfg = new IndexSanctions.Config();
        cfg.indexPath = props.getIndexPath();
        if (request != null) {
            cfg.url = orElse(request.getDbUrl(), props.getDbUrl());
            cfg.user = orElse(request.getDbUser(), props.getDbUser());
            cfg.pass = orElse(request.getDbPassword(), props.getDbPassword());
            cfg.fullRebuild = Boolean.TRUE.equals(request.getFullRebuild());
            cfg.activeStatusEquals = request.getActiveStatusEquals();
            if (request.getRamMB() != null) cfg.ramBufferMB = request.getRamMB();
            if (request.getBatch() != null) cfg.batchSize = request.getBatch();
            if (request.getCommitSec() != null) cfg.commitEvery = Duration.ofSeconds(request.getCommitSec());
        } else {
            cfg.url = props.getDbUrl();
            cfg.user = props.getDbUser();
            cfg.pass = props.getDbPassword();
        }
        if (cfg.url == null || cfg.user == null || cfg.pass == null) {
            throw new IllegalArgumentException("DB configuration missing. Provide in request body or application properties.");
        }
        return cfg;
    }

    private static <T> T orElse(T a, T b) { return a != null ? a : b; }
}

