package org.lucenetry;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.miscellaneous.PerFieldAnalyzerWrapper;
import org.apache.lucene.document.*;
import org.apache.lucene.index.*;
import org.apache.lucene.search.similarities.BM25Similarity;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class IndexSanctions {

    public static class Config {
        public Path indexPath = Path.of("sanctions_index");
        public boolean fullRebuild = false; // if true -> delete index first
        public double ramBufferMB = 512;    // tune
        public int batchSize = 1000;        // tune
        public Duration commitEvery = Duration.ofSeconds(30); // safety
        // DB
        public String url;
        public String user;
        public String pass;
        // Optional: filter only active rows
        public String activeStatusEquals = null; // e.g. "Active"
    }

    static class PersonRecord {
        String id;
        String activeStatus;
        String sdnName;
        String idNumber;
        String category;
        String countries;
        String date;
        String lastUpdate;
        String sanctionId;
        String sanctionReferenceName;
        String subCategory;
        String type;
        String dateOfBirth;
        String passportId;
        String occupation;
        String relationship;
        String firstName;
        String middleName;
        String lastName;
        String maidenName;
        String categoryName;
        String subcategoryName;
        String referenceName;
    }

    public static void run(Config cfg) throws Exception {
        Analyzer name = Analyzers.nameAnalyzer();
        Analyzer nameAuto = Analyzers.nameAutocompleteAnalyzer();
        Analyzer perField = new PerFieldAnalyzerWrapper(
                name, Map.of("sdnname_autocomplete", nameAuto));

        Directory dir = FSDirectory.open(cfg.indexPath);
        IndexWriterConfig iwc = new IndexWriterConfig(perField);
        iwc.setSimilarity(new BM25Similarity());
        iwc.setRAMBufferSizeMB(cfg.ramBufferMB);
        iwc.setMaxBufferedDocs(cfg.batchSize);
        iwc.setOpenMode(cfg.fullRebuild ? IndexWriterConfig.OpenMode.CREATE : IndexWriterConfig.OpenMode.CREATE_OR_APPEND);
        iwc.setCommitOnClose(true);

        try (IndexWriter writer = new IndexWriter(dir, iwc)) {

            if (cfg.fullRebuild) {
                writer.deleteAll();
                writer.commit();
            }

            final int BATCH_SIZE = cfg.batchSize > 0 ? cfg.batchSize : 5000;
            final int INDEXER_THREADS = Math.max(2, Runtime.getRuntime().availableProcessors() - 1);
            final java.util.concurrent.BlockingQueue<List<SanctionRow>> queue = new java.util.concurrent.ArrayBlockingQueue<>(8);
            final AtomicBoolean done = new AtomicBoolean(false);

            ExecutorService exec = Executors.newFixedThreadPool(1 + INDEXER_THREADS);

            // Producers: one per partition (sanction_active, sanction_inactive)
            String[] partitions = new String[] { "sanction_active", "sanction_inactive" };
            AtomicInteger producersRemaining = new AtomicInteger(partitions.length);

            for (String part : partitions) {
                exec.submit(() -> {
                    String sql = """
                                WITH joined AS (
                                   SELECT
                                    sp.id::text AS id,
                                    sp.active_status,
                                    sp.id_number,
                                    sp.sdnname,
                                    sp.category,
                                    sp.countries,
                                    sp.date,
                                    sp.last_update,
                                    sp.sanction_id,
                                    sp.sanction_reference_name,
                                    sp.sub_category,
                                    sp.type,
                                    sp.date_of_birth,
                                    sp.passport_id,
                                    sp.occupation,
                                    sp.relationship,
                                    sp.first_name,
                                    sp.middle_name,
                                    sp.last_name,
                                    sp.maiden_name,
                                    sc.category_name,
                                    ssc.subcategory_name,
                                    sr.reference_name
                                   FROM %s sp
                                   LEFT JOIN sanction_category sc
                                          ON sc.sanction_id = sp.sanction_id
                                         AND (sc.type = sp.type OR sc.type IS NULL OR sp.type IS NULL)
                                   LEFT JOIN sanction_subcategory ssc
                                          ON ssc.category_id = sc.id
                                   LEFT JOIN sanction_reference sr
                                          ON sr.subcategory_id = ssc.id
                                 )
                                 SELECT
                                   id,
                                    active_status,
                                    id_number,
                                    sdnname,
                                    category,
                                    countries,
                                    date,
                                    last_update,
                                    sanction_id,
                                    sanction_reference_name,
                                    sub_category,
                                    type,
                                    date_of_birth,
                                    passport_id,
                                    occupation,
                                    relationship,
                                    first_name,
                                    middle_name,
                                    last_name,
                                    maiden_name,
                                   string_agg(
                                     DISTINCT category_name,
                                     ', ' ORDER BY category_name
                                   ) AS categories,
                                   string_agg(
                                     DISTINCT (category_name || '>' || subcategory_name),
                                     ', ' ORDER BY (category_name || '>' || subcategory_name)
                                   ) FILTER (WHERE category_name IS NOT NULL AND subcategory_name IS NOT NULL)
                                   AS category_subcategories,
                                   string_agg(
                                     DISTINCT reference_name,
                                     ', ' ORDER BY reference_name
                                   ) AS reference_names
                                 FROM joined
                                 GROUP BY id,
                                    active_status,
                                    id_number,
                                    sdnname,
                                    category,
                                    countries,
                                    date,
                                    last_update,
                                    sanction_id,
                                    sanction_reference_name,
                                    sub_category,
                                    type,
                                    date_of_birth,
                                    passport_id,
                                    occupation,
                                    relationship,
                                    first_name,
                                    middle_name,
                                    last_name,
                                    maiden_name
                                 ORDER BY id
                                """.formatted(part);

                    try (Connection c = Db.connect(cfg.url, cfg.user, cfg.pass)) {
                        c.setAutoCommit(false);
                        c.setReadOnly(true);

                        try (PreparedStatement ps = c.prepareStatement(sql,
                                ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY)) {
                            ps.setFetchSize(10_000); // server-side cursor
                            try (ResultSet rs = ps.executeQuery()) {
                                List<SanctionRow> batch = new ArrayList<>(BATCH_SIZE);
                                while (rs.next()) {
                                    SanctionRow r = mapRow(rs);
                                    batch.add(r);
                                    if (batch.size() >= BATCH_SIZE) {
                                        queue.put(batch); // backpressure
                                        batch = new ArrayList<>(BATCH_SIZE);
                                    }
                                }
                                if (!batch.isEmpty()) {
                                    queue.put(batch);
                                }
                            }
                        }
                    } catch (Exception e) {
                        e.printStackTrace();
                        throw new RuntimeException(e);
                    } finally {
                        if (producersRemaining.decrementAndGet() == 0) {
                            done.set(true);
                        }
                    }
                    return null;
                });
            }

            // Indexers
            for (int i = 0; i < INDEXER_THREADS; i++) {
                exec.submit(() -> {
                    try {
                        while (!done.get() || !queue.isEmpty()) {
                            List<SanctionRow> batch = queue.poll(200, TimeUnit.MILLISECONDS);
                            if (batch == null) continue;

                            List<Document> docs = new ArrayList<>(batch.size());
                            for (SanctionRow r : batch) {
                                Document d = toDoc(r);
                                docs.add(d);
                            }
                            writer.addDocuments(docs); // one call per batch
                        }
                    } finally {
                        // nothing per-thread to close here
                    }
                    return null;
                });
            }

            // Shutdown & commit
            exec.shutdown();
            exec.awaitTermination(7, TimeUnit.DAYS);
            writer.commit();
            // writer.forceMerge(1); // optional: uncomment if a single segment is required
            writer.close();
            System.out.println("Indexing complete.");
        }
    }

    private static Document toDoc(ResultSet rs) {
        Document d = new Document();

        try {
            // Exact match / keyword fields
            addStringField(d, "category", rs, "category", true);
            addStringField(d, "sanction_id", rs, "sanction_id", true);
            addStringField(d, "active_status", rs, "active_status", true);
            addStringField(d, "type", rs, "type", true);
            addStringField(d, "passport_id", rs, "passport_id", true);
            addStoredField(d, "id_number", rs, "id_number");
            addStringField(d, "countries", rs, "countries", true);
            addStringField(d, "occupation", rs, "occupation", true);
            addStringField(d, "relationship", rs, "relationship", true);
            addStringField(d, "category_name", rs, "category_name", true);
            addStringField(d, "sub_category", rs, "sub_category", true);
            addStringField(d, "subcategory_name", rs, "subcategory_name", true);
            addStringField(d, "sanction_reference_name", rs, "sanction_reference_name", true);
            addStringField(d, "reference_name", rs, "reference_name", true);

            // Full-text search fields
            addTextField(d, "sdnname", rs, "sdnname", true);

            // Autocomplete support
            addTextField(d, "sdnname_autocomplete", rs, "sdnname", false);

            // Stored-only fields (not indexed but retrievable)
            addStringField(d, "id", rs, "id", true);
            addStoredField(d, "date", rs, "date");
            addStoredField(d, "last_update", rs, "last_update");
            addStoredField(d, "date_of_birth", rs, "date_of_birth");
            // Names (searchable)
            addStoredField(d, "first_name", rs, "first_name");
            addStoredField(d, "middle_name", rs, "middle_name");
            addStoredField(d, "last_name", rs, "last_name");
            addStoredField(d, "maiden_name", rs, "maiden_name");

        } catch (Exception e) {
            throw new RuntimeException(e.getMessage());
        }

        return d;
    }

    private static class SanctionRow {
        String id;
        String active_status;
        String id_number;
        String sdnname;
        String category;
        String countries;
        String date;
        String last_update;
        String sanction_id;
        String sanction_reference_name;
        String sub_category;
        String type;
        String date_of_birth;
        String passport_id;
        String occupation;
        String relationship;
        String first_name;
        String middle_name;
        String last_name;
        String maiden_name;
        String categories; // aggregated optional
        String category_subcategories; // aggregated optional
        String reference_names; // aggregated optional
    }

    private static SanctionRow mapRow(ResultSet rs) throws SQLException {
        SanctionRow r = new SanctionRow();
        r.id = rs.getString("id");
        r.active_status = rs.getString("active_status");
        r.id_number = rs.getString("id_number");
        r.sdnname = rs.getString("sdnname");
        r.category = rs.getString("category");
        r.countries = rs.getString("countries");
        r.date = rs.getString("date");
        r.last_update = rs.getString("last_update");
        r.sanction_id = rs.getString("sanction_id");
        r.sanction_reference_name = rs.getString("sanction_reference_name");
        r.sub_category = rs.getString("sub_category");
        r.type = rs.getString("type");
        r.date_of_birth = rs.getString("date_of_birth");
        r.passport_id = rs.getString("passport_id");
        r.occupation = rs.getString("occupation");
        r.relationship = rs.getString("relationship");
        r.first_name = rs.getString("first_name");
        r.middle_name = rs.getString("middle_name");
        r.last_name = rs.getString("last_name");
        r.maiden_name = rs.getString("maiden_name");
        // aggregated, if present
        try { r.categories = rs.getString("categories"); } catch (SQLException ignore) {}
        try { r.category_subcategories = rs.getString("category_subcategories"); } catch (SQLException ignore) {}
        try { r.reference_names = rs.getString("reference_names"); } catch (SQLException ignore) {}
        return r;
    }

    private static Document toDoc(SanctionRow r) {
        Document d = new Document();
        // Exact match / keyword fields
        addStringField(d, "category", r.category, true);
        addStringField(d, "sanction_id", r.sanction_id, true);
        addStringField(d, "active_status", r.active_status, true);
        addStringField(d, "type", r.type, true);
        addStringField(d, "passport_id", r.passport_id, true);
        if (r.id_number != null) d.add(new StoredField("id_number", r.id_number));
        addStringField(d, "countries", r.countries, true);
        addStringField(d, "occupation", r.occupation, true);
        addStringField(d, "relationship", r.relationship, true);
        // These specific name fields may not be present; kept for parity
        // with the original mapping where missing columns were ignored.
        addStringField(d, "category_name", null, true);
        addStringField(d, "sub_category", r.sub_category, true);
        addStringField(d, "subcategory_name", null, true);
        addStringField(d, "sanction_reference_name", r.sanction_reference_name, true);
        addStringField(d, "reference_name", null, true);

        // Full-text search fields
        addTextField(d, "sdnname", r.sdnname, true);

        // Autocomplete support
        addTextField(d, "sdnname_autocomplete", r.sdnname, false);

        // Stored-only fields
        addStringField(d, "id", r.id, true);
        if (r.date != null) d.add(new StoredField("date", r.date));
        if (r.last_update != null) d.add(new StoredField("last_update", r.last_update));
        if (r.date_of_birth != null) d.add(new StoredField("date_of_birth", r.date_of_birth));
        if (r.first_name != null) d.add(new StoredField("first_name", r.first_name));
        if (r.middle_name != null) d.add(new StoredField("middle_name", r.middle_name));
        if (r.last_name != null) d.add(new StoredField("last_name", r.last_name));
        if (r.maiden_name != null) d.add(new StoredField("maiden_name", r.maiden_name));

        // Optional aggregated info as stored fields (for display)
        if (r.categories != null) d.add(new StoredField("categories", r.categories));
        if (r.category_subcategories != null) d.add(new StoredField("category_subcategories", r.category_subcategories));
        if (r.reference_names != null) d.add(new StoredField("reference_names", r.reference_names));

        // Also index keyword versions for filtering (multi-valued, lower-cased)
        addKeywordCsv(d, "categories_kw", r.categories);
        addKeywordCsv(d, "category_subcategories_kw", r.category_subcategories);
        addKeywordCsv(d, "reference_names_kw", r.reference_names);

        return d;
    }

    private static void addStringField(Document d, String fieldName, String value, boolean store) {
        if (value != null) {
            d.add(new StringField(fieldName, value, store ? Field.Store.YES : Field.Store.NO));
        }
    }

    private static void addKeywordCsv(Document d, String field, String csv) {
        if (csv == null || csv.isBlank()) return;
        String[] parts = csv.split(",");
        for (String p : parts) {
            String v = p.trim();
            if (v.isEmpty()) continue;
            d.add(new StringField(field, v.toLowerCase(), Field.Store.NO));
        }
    }

    private static void addTextField(Document d, String fieldName, String value, boolean store) {
        if (value != null && !value.isBlank()) {
            d.add(new TextField(fieldName, value, store ? Field.Store.YES : Field.Store.NO));
        }
    }


    private static void addStringField(Document d, String fieldName, ResultSet rs, String col, boolean store) {
        try {
            String value = rs.getString(col);
            if (value != null) {
                d.add(new StringField(fieldName, value, store ? Field.Store.YES : Field.Store.NO));
            }
        } catch (SQLException ignored) {}
    }

    private static void addTextField(Document d, String fieldName, ResultSet rs, String col, boolean store) {
        try {
            String value = rs.getString(col);
            if (value != null && !value.isBlank()) {
                d.add(new TextField(fieldName, value, store ? Field.Store.YES : Field.Store.NO));
            }
        } catch (SQLException ignored) {}
    }

    private static void addStoredField(Document d, String fieldName, ResultSet rs, String col) {
        try {
            String value = rs.getString(col);
            if (value != null) {
                d.add(new StoredField(fieldName, value));
            }
        } catch (SQLException ignored) {}
    }

}
