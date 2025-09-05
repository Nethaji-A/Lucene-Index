package org.lucenetry.api.dto;

import jakarta.validation.constraints.NotBlank;

public class IndexRequest {
    // If not provided, fall back to application properties
    private String dbUrl;
    private String dbUser;
    private String dbPassword;

    // Options
    private Boolean fullRebuild = Boolean.FALSE;
    private String activeStatusEquals = "Active"; // default matches CLI
    private Double ramMB = 512d;
    private Integer batch = 5000;
    private Integer commitSec = 30;

    public String getDbUrl() { return dbUrl; }
    public void setDbUrl(String dbUrl) { this.dbUrl = dbUrl; }
    public String getDbUser() { return dbUser; }
    public void setDbUser(String dbUser) { this.dbUser = dbUser; }
    public String getDbPassword() { return dbPassword; }
    public void setDbPassword(String dbPassword) { this.dbPassword = dbPassword; }
    public Boolean getFullRebuild() { return fullRebuild; }
    public void setFullRebuild(Boolean fullRebuild) { this.fullRebuild = fullRebuild; }
    public String getActiveStatusEquals() { return activeStatusEquals; }
    public void setActiveStatusEquals(String activeStatusEquals) { this.activeStatusEquals = activeStatusEquals; }
    public Double getRamMB() { return ramMB; }
    public void setRamMB(Double ramMB) { this.ramMB = ramMB; }
    public Integer getBatch() { return batch; }
    public void setBatch(Integer batch) { this.batch = batch; }
    public Integer getCommitSec() { return commitSec; }
    public void setCommitSec(Integer commitSec) { this.commitSec = commitSec; }
}

