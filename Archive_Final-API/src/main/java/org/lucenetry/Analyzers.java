package org.lucenetry;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.TokenFilterFactory;
import org.apache.lucene.analysis.custom.CustomAnalyzer;
import org.apache.lucene.analysis.miscellaneous.ASCIIFoldingFilterFactory;
import org.apache.lucene.analysis.core.LowerCaseFilterFactory;
import org.apache.lucene.analysis.ngram.EdgeNGramFilterFactory;
import org.apache.lucene.analysis.standard.StandardTokenizerFactory;
import org.apache.lucene.analysis.synonym.SynonymGraphFilterFactory;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

public final class Analyzers {

    private Analyzers() {}

    /** Main analyzer for names: lowercase + ASCII folding, no stopwords. */
    public static Analyzer nameAnalyzer() throws Exception {
        return CustomAnalyzer.builder()
                .withTokenizer(StandardTokenizerFactory.class)
                .addTokenFilter(LowerCaseFilterFactory.class)
                .addTokenFilter(ASCIIFoldingFilterFactory.class)
                .build();
    }

    /** Autocomplete analyzer: same as name analyzer + edge ngrams (index-time). */
    public static Analyzer nameAutocompleteAnalyzer() throws Exception {
        return CustomAnalyzer.builder()
                .withTokenizer(StandardTokenizerFactory.class)
                .addTokenFilter(LowerCaseFilterFactory.class)
                .addTokenFilter(ASCIIFoldingFilterFactory.class)
                .addTokenFilter(EdgeNGramFilterFactory.class,
                        "minGramSize", "2",
                        "maxGramSize", "20")
                .build();
    }

    /**
     * Optional: name analyzer with synonyms.
     * Provide a synonyms file with mappings/transliterations, e.g.
     *   muhammad, mohammed, mohamed
     *   abd, abdel, abdul
     */
    public static Analyzer nameAnalyzerWithSynonyms(Path synonymsFile) throws Exception {
        Map<String, String> synArgs = new HashMap<>();
        synArgs.put("synonyms", synonymsFile.toAbsolutePath().toString());
        synArgs.put("expand", "true");
        synArgs.put("format", "solr"); // or wordnet

        return CustomAnalyzer.builder()
                .withTokenizer(StandardTokenizerFactory.class)
                .addTokenFilter(LowerCaseFilterFactory.class)
                .addTokenFilter(ASCIIFoldingFilterFactory.class)
                .addTokenFilter(SynonymGraphFilterFactory.class, synArgs)
                .build();
    }

    /** Optional: add a phonetic field (Double Metaphone) for name matching. */
//    public static Analyzer phoneticAnalyzer() throws Exception {
//        Map<String, String> args = new HashMap<>();
//        args.put("encoder", "DoubleMetaphone");
//        args.put("inject", "true"); // keep original + add phonetic tokens
//        return CustomAnalyzer.builder()
//                .withTokenizer(StandardTokenizerFactory.class)
//                .addTokenFilter(LowerCaseFilterFactory.class)
//                .addTokenFilter(ASCIIFoldingFilterFactory.class)
//                .addTokenFilter(PhoneticFilterFactory.class, args)
//                .build();
//    }
}
