package com.shop.dao;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * Provides JDBC connections to DAOs and services.
 * Defaults to DBConnection::getConnection in production; injectable for unit tests.
 */
@FunctionalInterface
public interface ConnectionProvider {
    Connection getConnection() throws SQLException;
}
