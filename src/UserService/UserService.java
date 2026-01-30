
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpExchange;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

class ServiceConfig {
  int port;
  String ip;
}

class BadRequestException extends RuntimeException {
}

class NotFoundException extends RuntimeException {
}

class ConflictException extends RuntimeException {
}

class UnauthorizedException extends RuntimeException {
}

class UserDatabase {
  private static final String DB_URL = "jdbc:sqlite:users.db";
  private static final String EMAIL_REGEX = "^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$";

  // Initialize DB and table
  static {
    try (Connection conn = DriverManager.getConnection(DB_URL);
        Statement stmt = conn.createStatement()) {

      stmt.execute("""
            CREATE TABLE IF NOT EXISTS users (
              id INTEGER PRIMARY KEY,
              username TEXT NOT NULL,
              email TEXT NOT NULL,
              password TEXT NOT NULL
            )
          """);

    } catch (Exception e) {
      throw new RuntimeException("Failed to init DB", e);
    }
  }

  /*
   * =========================
   * CREATE USER
   * =========================
   */
  public static void createUser(int id, String username, String email, String password) throws Exception {

    // ---- 400: missing / invalid fields ----
    if (id <= 0)
      throw new IllegalArgumentException("Invalid id");

    if (username == null || username.trim().isEmpty())
      throw new IllegalArgumentException("Username required");

    if (email == null || email.trim().isEmpty())
      throw new IllegalArgumentException("Email required");

    if (!email.matches(EMAIL_REGEX))
      throw new IllegalArgumentException("Invalid email");

    if (password == null || password.trim().isEmpty())
      throw new IllegalArgumentException("Password required");

    // ---- 409: id already exists ----
    if (userExists(id))
      throw new IllegalStateException("409");

    try (Connection conn = DriverManager.getConnection(DB_URL);
        PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO users (id, username, email, password) VALUES (?, ?, ?, ?)")) {

      ps.setInt(1, id);
      ps.setString(2, username);
      ps.setString(3, email);
      ps.setString(4, password);
      ps.executeUpdate();
    }
  }

  /*
   * =========================
   * UPDATE USER
   * =========================
   */
  public static void updateUser(int id, String username, String email, String password) throws Exception {

    if (id <= 0)
      throw new IllegalArgumentException("Invalid id");

    // ---- 400: nothing to update ----
    if (username == null && email == null && password == null)
      throw new IllegalArgumentException("No fields provided");

    // ---- 404: user does not exist ----
    if (!userExists(id))
      throw new IllegalStateException("404");

    if (email != null && !email.matches(EMAIL_REGEX))
      throw new IllegalArgumentException("Invalid email");

    StringBuilder sql = new StringBuilder("UPDATE users SET ");
    boolean first = true;

    if (username != null) {
      sql.append("username = ?");
      first = false;
    }
    if (email != null) {
      if (!first)
        sql.append(", ");
      sql.append("email = ?");
      first = false;
    }
    if (password != null) {
      if (!first)
        sql.append(", ");
      sql.append("password = ?");
    }

    sql.append(" WHERE id = ?");

    try (Connection conn = DriverManager.getConnection(DB_URL);
        PreparedStatement ps = conn.prepareStatement(sql.toString())) {

      int index = 1;
      if (username != null)
        ps.setString(index++, username);
      if (email != null)
        ps.setString(index++, email);
      if (password != null)
        ps.setString(index++, password);
      ps.setInt(index, id);

      ps.executeUpdate();
    }
  }

  /*
   * =========================
   * DELETE USER
   * =========================
   */
  public static void deleteUser(int id, String username, String email, String password) throws Exception {

    // ---- 400: missing fields ----
    if (id <= 0 ||
        username == null || username.isEmpty() ||
        email == null || email.isEmpty() ||
        password == null || password.isEmpty())
      throw new IllegalArgumentException("Missing fields");

    try (Connection conn = DriverManager.getConnection(DB_URL);
        PreparedStatement ps = conn.prepareStatement(
            "DELETE FROM users WHERE id = ? AND username = ? AND email = ? AND password = ?")) {

      ps.setInt(1, id);
      ps.setString(2, username);
      ps.setString(3, email);
      ps.setString(4, password);

      int rows = ps.executeUpdate();

      // ---- 401 or 404 ----
      if (rows == 0) {
        if (!userExists(id))
          throw new IllegalStateException("404"); // user not found
        else
          throw new SecurityException("401"); // fields don’t match
      }
    }
  }

  /*
   * =========================
   * GET USER
   * =========================
   */
  public static String getUserJson(int id) throws Exception {

    if (id <= 0)
      throw new IllegalArgumentException("Invalid id");

    try (Connection conn = DriverManager.getConnection(DB_URL);
        PreparedStatement ps = conn.prepareStatement("SELECT id, username, email FROM users WHERE id = ?")) {

      ps.setInt(1, id);
      ResultSet rs = ps.executeQuery();

      if (!rs.next())
        throw new IllegalStateException("404");

      return """
            {
              "id": %d,
              "username": "%s",
              "email": "%s"
            }
          """.formatted(
          rs.getInt("id"),
          rs.getString("username"),
          rs.getString("email"));
    }
  }

  /*
   * =========================
   * HELPERS
   * =========================
   */
  private static boolean userExists(int id) throws SQLException {
    try (Connection conn = DriverManager.getConnection(DB_URL);
        PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM users WHERE id = ?")) {

      ps.setInt(1, id);
      ResultSet rs = ps.executeQuery();
      return rs.next();
    }
  }
}

public class UserService {

  public static void main(String[] args) throws IOException {
    if (args.length < 1) {
      System.err.println("Usage: java UserService <config.json>");
      System.exit(1);
    }

    String serviceName = "UserService";
    String configPath = args[0];

    String json = readFile(configPath);
    ServiceConfig config = parseServiceConfig(json, serviceName);

    HttpServer server = HttpServer.create(
        new InetSocketAddress(config.ip, config.port), 0);

    server.setExecutor(Executors.newFixedThreadPool(20));
    server.createContext("/user", new UserHandler());
    server.start();

    System.out.println("UserService started on " + config.ip + ":" + config.port);
  }

  /*
   * =========================
   * CONFIG
   * =========================
   */
  static String readFile(String path) throws IOException {
    StringBuilder sb = new StringBuilder();
    try (BufferedReader br = new BufferedReader(
        new InputStreamReader(new java.io.FileInputStream(path), StandardCharsets.UTF_8))) {
      String line;
      while ((line = br.readLine()) != null) {
        sb.append(line);
      }
    }
    return sb.toString();
  }

  static ServiceConfig parseServiceConfig(String json, String serviceName) {
    String key = "\"" + serviceName + "\"";
    int keyIndex = json.indexOf(key);
    if (keyIndex == -1)
      throw new RuntimeException("No config found for " + serviceName);

    int start = json.indexOf("{", keyIndex);
    int end = json.indexOf("}", start);
    String block = json.substring(start + 1, end);

    ServiceConfig config = new ServiceConfig();

    for (String entry : block.split(",")) {
      String[] kv = entry.split(":");
      String k = kv[0].replace("\"", "").trim();
      String v = kv[1].replace("\"", "").trim();

      if (k.equals("port"))
        config.port = Integer.parseInt(v);
      else if (k.equals("ip"))
        config.ip = v;
    }
    return config;
  }

  /*
   * =========================
   * HANDLER
   * =========================
   */
  static class UserHandler implements HttpHandler {

    @Override
    public void handle(HttpExchange exchange) throws IOException {
      try {
        if ("POST".equalsIgnoreCase(exchange.getRequestMethod()))
          handlePost(exchange);
        else if ("GET".equalsIgnoreCase(exchange.getRequestMethod()))
          handleGet(exchange);
        else
          sendStatus(exchange, 405);

      } catch (IllegalArgumentException e) {
        sendStatus(exchange, 400);

      } catch (SecurityException e) {
        sendStatus(exchange, 401);

      } catch (IllegalStateException e) {
        if ("404".equals(e.getMessage()))
          sendStatus(exchange, 404);
        else if ("409".equals(e.getMessage()))
          sendStatus(exchange, 409);
        else
          sendStatus(exchange, 400);

      } catch (Exception e) {
        e.printStackTrace();
        sendStatus(exchange, 500);
      }
    }

    /* ---------- POST ---------- */
    private void handlePost(HttpExchange exchange) throws Exception {
      String body = getRequestBody(exchange);
      String command = getJsonValue(body, "command");

      if ("create".equalsIgnoreCase(command)) {
        UserDatabase.createUser(
            getJsonInt(body, "id"),
            getJsonValue(body, "username"),
            getJsonValue(body, "email"),
            getJsonValue(body, "password"));
        sendStatus(exchange, 200);

      } else if ("update".equalsIgnoreCase(command)) {
        UserDatabase.updateUser(
            getJsonInt(body, "id"),
            getJsonValue(body, "username"),
            getJsonValue(body, "email"),
            getJsonValue(body, "password"));
        sendStatus(exchange, 200);

      } else if ("delete".equalsIgnoreCase(command)) {
        UserDatabase.deleteUser(
            getJsonInt(body, "id"),
            getJsonValue(body, "username"),
            getJsonValue(body, "email"),
            getJsonValue(body, "password"));
        sendStatus(exchange, 200);

      } else {
        sendStatus(exchange, 400);
      }
    }

    /* ---------- GET ---------- */
    private void handleGet(HttpExchange exchange) throws Exception {
      String[] parts = exchange.getRequestURI().getPath().split("/");
      if (parts.length != 3)
        throw new IllegalArgumentException();

      String json = UserDatabase.getUserJson(Integer.parseInt(parts[2]));
      sendJson(exchange, json);
    }

    /*
     * =========================
     * HELPERS
     * =========================
     */
    private static void sendStatus(HttpExchange ex, int code) throws IOException {
      ex.sendResponseHeaders(code, -1);
      ex.close();
    }

    private static void sendJson(HttpExchange ex, String json) throws IOException {
      byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
      ex.getResponseHeaders().set("Content-Type", "application/json");
      ex.sendResponseHeaders(200, bytes.length);
      ex.getResponseBody().write(bytes);
      ex.close();
    }

    private static String getRequestBody(HttpExchange ex) throws IOException {
      try (BufferedReader br = new BufferedReader(
          new InputStreamReader(ex.getRequestBody(), StandardCharsets.UTF_8))) {
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null)
          sb.append(line);
        return sb.toString();
      }
    }

    // Minimal JSON parsing
    private static String getJsonValue(String json, String key) {
      String search = "\"" + key + "\"";
      int idx = json.indexOf(search);
      if (idx == -1)
        return null;

      int colon = json.indexOf(":", idx);
      int comma = json.indexOf(",", colon);
      int endBrace = json.indexOf("}", colon);
      int end = (comma == -1) ? endBrace : Math.min(comma, endBrace);

      String val = json.substring(colon + 1, end).trim();
      if (val.startsWith("\"") && val.endsWith("\""))
        val = val.substring(1, val.length() - 1);
      return val.equals("null") ? null : val;
    }

    private static int getJsonInt(String json, String key) {
      String val = getJsonValue(json, key);
      return val == null ? 0 : Integer.parseInt(val);
    }
  }
}
