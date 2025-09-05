package org.lucenetry.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

@Component
@ConfigurationProperties(prefix = "app")
public class AppProperties {
    private Path indexPath = Path.of("sanctions_index");
    private String dbUrl;
    private String dbUser;
    private String dbPassword;
    // 0 or negative = auto (cores-1)
    private int searchThreads = 0;

    public Path getIndexPath() { return indexPath; }
    public void setIndexPath(Path indexPath) { this.indexPath = indexPath; }

    public String getDbUrl() { return dbUrl; }
    public void setDbUrl(String dbUrl) { this.dbUrl = dbUrl; }

    public String getDbUser() { return dbUser; }
    public void setDbUser(String dbUser) { this.dbUser = dbUser; }

    public String getDbPassword() { return dbPassword; }
    public void setDbPassword(String dbPassword) { this.dbPassword = dbPassword; }

    public int getSearchThreads() { return searchThreads; }
    public void setSearchThreads(int searchThreads) { this.searchThreads = searchThreads; }
}
