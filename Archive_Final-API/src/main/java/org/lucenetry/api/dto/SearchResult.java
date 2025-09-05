package org.lucenetry.api.dto;

import java.util.Map;

public class SearchResult {
    private float score;
    private Map<String, String> fields;

    public SearchResult() {}
    public SearchResult(float score, Map<String, String> fields) {
        this.score = score;
        this.fields = fields;
    }

    public float getScore() { return score; }
    public void setScore(float score) { this.score = score; }
    public Map<String, String> getFields() { return fields; }
    public void setFields(Map<String, String> fields) { this.fields = fields; }
}

