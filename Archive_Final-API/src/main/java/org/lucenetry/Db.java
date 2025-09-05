package org.lucenetry;

import java.sql.*;

public final class Db {
    private Db() {}

    public static Connection connect(
            String url, String user, String pass) throws SQLException {
        // Caller closes
        return DriverManager.getConnection(url, user, pass);
    }
}