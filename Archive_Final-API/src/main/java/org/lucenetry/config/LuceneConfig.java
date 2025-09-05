package org.lucenetry.config;

import org.apache.lucene.analysis.Analyzer;
import org.lucenetry.Analyzers;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class LuceneConfig {

    @Bean
    public Analyzer nameAnalyzer() throws Exception {
        return Analyzers.nameAnalyzer();
    }
}

