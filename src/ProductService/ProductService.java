
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpExchange;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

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

class ProductDatabase {
  private static final String DB_URL = "jdbc:sqlite:products.db";

  // ---- INIT DB ----
  static {
    try (Connection conn = DriverManager.getConnection(DB_URL);
        Statement stmt = conn.createStatement()) {

      stmt.execute("""
            CREATE TABLE IF NOT EXISTS products (
              id INTEGER PRIMARY KEY,
              name TEXT NOT NULL,
              description TEXT NOT NULL,
              price REAL NOT NULL,
              quantity INTEGER NOT NULL
            )
          """);

    } catch (Exception e) {
      throw new RuntimeException("Failed to init product DB", e);
    }
  }

  /*
   * =========================
   * CREATE PRODUCT
   * =========================
   */
  public static void createProduct(
      int id,
      String name,
      String description,
      double price,
      int quantity) throws Exception {

    if (id <= 0 || name == null || name.isEmpty())
      throw new IllegalArgumentException();

    if (description == null || description.isEmpty())
      throw new IllegalArgumentException();

    if (price < 0 || quantity < 0)
      throw new IllegalArgumentException();

    if (productExists(id))
      throw new IllegalStateException("409");

    try (Connection conn = DriverManager.getConnection(DB_URL);
        PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO products (id, name, description, price, quantity) VALUES (?, ?, ?, ?, ?)")) {

      ps.setInt(1, id);
      ps.setString(2, name);
      ps.setString(3, description);
      ps.setDouble(4, price);
      ps.setInt(5, quantity);
      ps.executeUpdate();
    }
  }

  /*
   * =========================
   * UPDATE PRODUCT
   * =========================
   */
  public static void updateProduct(
      int id,
      String name,
      String description,
      Double price,
      Integer quantity) throws Exception {

    if (id <= 0)
      throw new IllegalArgumentException();

    if (name == null && description == null && price == null && quantity == null)
      throw new IllegalArgumentException();

    if (name != null && name.isEmpty())
      throw new IllegalArgumentException();

    if (description != null && description.isEmpty())
      throw new IllegalArgumentException();

    if (price != null && price < 0)
      throw new IllegalArgumentException();

    if (quantity != null && quantity < 0)
      throw new IllegalArgumentException();

    if (!productExists(id))
      throw new IllegalStateException("404");

    StringBuilder sql = new StringBuilder("UPDATE products SET ");
    boolean first = true;

    if (name != null) {
      sql.append("name = ?");
      first = false;
    }
    if (description != null) {
      if (!first)
        sql.append(", ");
      sql.append("description = ?");
      first = false;
    }
    if (price != null) {
      if (!first)
        sql.append(", ");
      sql.append("price = ?");
      first = false;
    }
    if (quantity != null) {
      if (!first)
        sql.append(", ");
      sql.append("quantity = ?");
    }

    sql.append(" WHERE id = ?");

    try (Connection conn = DriverManager.getConnection(DB_URL);
        PreparedStatement ps = conn.prepareStatement(sql.toString())) {

      int idx = 1;
      if (name != null)
        ps.setString(idx++, name);
      if (description != null)
        ps.setString(idx++, description);
      if (price != null)
        ps.setDouble(idx++, price);
      if (quantity != null)
        ps.setInt(idx++, quantity);
      ps.setInt(idx, id);

      ps.executeUpdate();
    }
  }

  /*
   * =========================
   * DELETE PRODUCT
   * =========================
   */
  public static void deleteProduct(int id, String name, double price, int quantity) throws Exception {

    if (id <= 0 || name == null || name.isEmpty())
      throw new IllegalArgumentException();

    try (Connection conn = DriverManager.getConnection(DB_URL);
        PreparedStatement ps = conn.prepareStatement(
            "DELETE FROM products WHERE id = ? AND name = ? AND price = ? AND quantity = ?")) {

      ps.setInt(1, id);
      ps.setString(2, name);
      ps.setDouble(3, price);
      ps.setInt(4, quantity);

      int rows = ps.executeUpdate();

      if (rows == 0) {
        if (!productExists(id))
          throw new IllegalStateException("404");
        else
          throw new SecurityException("401");
      }
    }
  }

  /*
   * =========================
   * GET PRODUCT
   * =========================
   */
  public static String getProductJson(int id) throws Exception {

    if (id <= 0)
      throw new IllegalArgumentException();

    try (Connection conn = DriverManager.getConnection(DB_URL);
        PreparedStatement ps = conn.prepareStatement(
            "SELECT id, name, description, price, quantity FROM products WHERE id = ?")) {

      ps.setInt(1, id);
      ResultSet rs = ps.executeQuery();

      if (!rs.next())
        throw new IllegalStateException("404");

      return """
            {
              "id": %d,
              "name": "%s",
              "description": "%s",
              "price": %.2f,
              "quantity": %d
            }
          """.formatted(
          rs.getInt("id"),
          rs.getString("name"),
          rs.getString("description"),
          rs.getDouble("price"),
          rs.getInt("quantity"));
    }
  }

  private static boolean productExists(int id) throws SQLException {
    try (Connection conn = DriverManager.getConnection(DB_URL);
        PreparedStatement ps = conn.prepareStatement(
            "SELECT 1 FROM products WHERE id = ?")) {

      ps.setInt(1, id);
      return ps.executeQuery().next();
    }
  }
}

public class ProductService {

  public static void main(String[] args) throws IOException {
    if (args.length < 1) {
      System.err.println("Usage: java ProductService <config.json>");
      System.exit(1);
    }

    String json = readFile(args[0]);
    ServiceConfig config = parseServiceConfig(json, "ProductService");

    HttpServer server = HttpServer.create(
        new InetSocketAddress(config.ip, config.port), 0);

    server.setExecutor(Executors.newFixedThreadPool(20));
    server.createContext("/product", new ProductHandler());
    server.start();

    System.out.println("ProductService started on " + config.ip + ":" + config.port);
  }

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
    int keyIndex = json.indexOf("\"" + serviceName + "\"");
    if (keyIndex == -1)
      throw new RuntimeException("Missing config");

    int start = json.indexOf("{", keyIndex);
    int end = json.indexOf("}", start);
    String block = json.substring(start + 1, end);

    ServiceConfig cfg = new ServiceConfig();
    for (String e : block.split(",")) {
      String[] kv = e.split(":");
      String k = kv[0].replace("\"", "").trim();
      String v = kv[1].replace("\"", "").trim();
      if (k.equals("ip"))
        cfg.ip = v;
      if (k.equals("port"))
        cfg.port = Integer.parseInt(v);
    }
    return cfg;
  }

  static class ProductHandler implements HttpHandler {

    @Override
    public void handle(HttpExchange ex) throws IOException {
      try {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod()))
          handlePost(ex);
        else if ("GET".equalsIgnoreCase(ex.getRequestMethod()))
          handleGet(ex);
        else
          sendStatus(ex, 405);

      } catch (IllegalArgumentException e) {
        sendStatus(ex, 400);
      } catch (SecurityException e) {
        sendStatus(ex, 401);
      } catch (IllegalStateException e) {
        sendStatus(ex, "404".equals(e.getMessage()) ? 404 : 409);
      } catch (Exception e) {
        e.printStackTrace();
        sendStatus(ex, 500);
      }
    }

    private void handlePost(HttpExchange ex) throws Exception {
      String body = getBody(ex);
      String cmd = getJsonValue(body, "command");

      if ("create".equalsIgnoreCase(cmd)) {
        ProductDatabase.createProduct(
            getJsonInt(body, "id"),
            getJsonValue(body, "name"),
            getJsonValue(body, "description"),
            getJsonDouble(body, "price"),
            getJsonInt(body, "quantity"));
        sendStatus(ex, 200);

      } else if ("update".equalsIgnoreCase(cmd)) {
        ProductDatabase.updateProduct(
            getJsonInt(body, "id"),
            getJsonValue(body, "name"),
            getJsonValue(body, "description"),
            getJsonDoubleObj(body, "price"),
            getJsonIntObj(body, "quantity"));
        sendStatus(ex, 200);

      } else if ("delete".equalsIgnoreCase(cmd)) {
        String name = getJsonValue(body, "name");
        if (name == null || name.isEmpty())
          throw new IllegalArgumentException();

        ProductDatabase.deleteProduct(
            getJsonInt(body, "id"),
            name,
            getJsonDouble(body, "price"),
            getJsonInt(body, "quantity"));
        sendStatus(ex, 200);

      } else {
        sendStatus(ex, 400);
      }
    }

    private void handleGet(HttpExchange ex) throws Exception {
      String[] p = ex.getRequestURI().getPath().split("/");
      if (p.length != 3)
        throw new IllegalArgumentException();
      sendJson(ex, ProductDatabase.getProductJson(Integer.parseInt(p[2])));
    }

    private static void sendStatus(HttpExchange ex, int code) throws IOException {
      ex.sendResponseHeaders(code, -1);
      ex.close();
    }

    private static void sendJson(HttpExchange ex, String json) throws IOException {
      byte[] b = json.getBytes(StandardCharsets.UTF_8);
      ex.getResponseHeaders().set("Content-Type", "application/json");
      ex.sendResponseHeaders(200, b.length);
      ex.getResponseBody().write(b);
      ex.close();
    }

    private static String getBody(HttpExchange ex) throws IOException {
      try (BufferedReader br = new BufferedReader(
          new InputStreamReader(ex.getRequestBody(), StandardCharsets.UTF_8))) {
        StringBuilder sb = new StringBuilder();
        String l;
        while ((l = br.readLine()) != null)
          sb.append(l);
        return sb.toString();
      }
    }

    private static String getJsonValue(String json, String key) {
      int i = json.indexOf("\"" + key + "\"");
      if (i == -1)
        return null;
      int c = json.indexOf(":", i);
      int e = Math.min(
          json.indexOf(",", c) == -1 ? json.length() : json.indexOf(",", c),
          json.indexOf("}", c));
      String v = json.substring(c + 1, e).trim();
      if (v.startsWith("\""))
        v = v.substring(1, v.length() - 1);
      return "null".equals(v) ? null : v;
    }

    private static int getJsonInt(String j, String k) {
      String v = getJsonValue(j, k);
      if (v == null || !v.matches("-?\\d+"))
        throw new IllegalArgumentException();
      return Integer.parseInt(v);
    }

    private static Integer getJsonIntObj(String j, String k) {
      String v = getJsonValue(j, k);
      if (v == null)
        return null;
      if (!v.matches("-?\\d+"))
        throw new IllegalArgumentException();
      return Integer.parseInt(v);
    }

    private static double getJsonDouble(String j, String k) {
      String v = getJsonValue(j, k);
      if (v == null)
        throw new IllegalArgumentException();
      return Double.parseDouble(v);
    }

    private static Double getJsonDoubleObj(String j, String k) {
      String v = getJsonValue(j, k);
      if (v == null)
        return null;
      return Double.parseDouble(v);
    }
  }
}
