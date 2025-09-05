package org.lucenetry;

import org.apache.lucene.analysis.Analyzer;
import java.nio.file.Path;
import java.util.Scanner;
class Services
{
    private final Path INDEX_PATH = Path.of("sanctions_index");

    /**
     * Creating Index from Postgres to Lucene
     */
    public void createIndex(String url, String user, String password, Path index, boolean fullRebuild,
                            String onlyActive, double ramMB, int batch, int commitSec){
        try{

            IndexSanctions.Config cfg = new IndexSanctions.Config();
            cfg.url = url; cfg.user = user; cfg.pass = password;
            cfg.indexPath = index; cfg.fullRebuild = fullRebuild;
            cfg.ramBufferMB = ramMB; cfg.batchSize = batch;
            cfg.commitEvery = java.time.Duration.ofSeconds(commitSec);
            cfg.activeStatusEquals = onlyActive;

            IndexSanctions.run(cfg);

        } catch (Exception exception){
            System.out.printf("createIndex Exception %s", exception.getMessage());
        }
    }
    public void createIndex(String url, String user, String password){
        createIndex(url,user,password, INDEX_PATH,false,"Active",512,5000,30);
    }

    /**
     * Search by name (query parser)
     */
    public void searchIndex(String query){
        try{
            try (Analyzer analyzer = Analyzers.nameAnalyzer()) {
                try (SearchService svc = new SearchService(INDEX_PATH, analyzer)) {
                    var res = svc.searchByName(query, 1000, 1.75f);
                    printResults(res);
                }
            }
        }catch (Exception exception){
            System.out.printf("searchIndex Exception %s", exception.getMessage());
        }
    }
    private void printResults(java.util.List<SearchService.Result> results) {
        for (var r : results) {
            var d = r.doc;
            System.out.printf("%.2f  %s  id=%s  status=%s  country=%s  type=%s%n",
                    r.score,
                    d.get("sdnname"),
                    d.get("id"),
                    d.get("active_status"),
                    d.get("countries"),
                    d.get("type"));
        }
    }

}

public class LuceneMain {
    final static String DB_URL = "jdbc:postgresql://192.125.10.100:5433/postgres";
    final static String DB_User = "postgres";
    final static String DB_Password = "admin123";

    public static void main(String[] args){
        Scanner scanner = new Scanner(System.in);
        boolean running = true;
        Services services = new Services();

        while (running) {
            System.out.println("\n=== Sanctions Lucene Demo ===");
            System.out.println("1. Create Index");
            System.out.println("2. Simple Search");
            System.out.println("4. Exit");
            System.out.print("Choose option: ");
            int choice = Integer.parseInt(scanner.nextLine().trim());

            switch (choice) {
                case 1 -> {
                    System.out.print("Creating Index...");
                    services.createIndex(DB_URL,DB_User,DB_Password);
                }
                case 2 -> {
                    System.out.print("Enter search term: ");
                    String q = scanner.nextLine();
                    //Appending ~0.5 for query
                    q = q.concat("~0.5");
                    services.searchIndex(q);
                }
                case 4 -> {
                    running = false;
                    System.out.println("Exiting...");
                }
                default -> System.out.println("Invalid choice, try again.");
            }
        }

    }
}

