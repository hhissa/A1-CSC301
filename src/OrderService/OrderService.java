import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpExchange;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.concurrent.Executors;

/* =========================
   CONFIG
========================= */

class ServiceConfig {
  int port;
  String ip;
}

class RemoteService {
  String ip;
  int port;
}

/*
 * =========================
 * HTTP CLIENT
 * =========================
 */

class HttpClient {

  static String get(String url, int expected) throws Exception {
    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
    c.setRequestMethod("GET");

    if (c.getResponseCode() != expected)
      throw new IllegalStateException(String.valueOf(c.getResponseCode()));

    return new String(c.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
  }

  static void post(String url, String json, int expected) throws Exception {
    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
    c.setRequestMethod("POST");
    c.setRequestProperty("Content-Type", "application/json");
    c.setDoOutput(true);

    c.getOutputStream().write(json.getBytes(StandardCharsets.UTF_8));

    if (c.getResponseCode() != expected)
      throw new IllegalStateException(String.valueOf(c.getResponseCode()));
  }
}

/*
 * =========================
 * ORDER DATABASE
 * =========================
 */

class OrderDatabase {
  private static final String DB_URL = "jdbc:sqlite:orders.db";

  static {
    try (Connection c = DriverManager.getConnection(DB_URL);
        Statement s = c.createStatement()) {

      s.execute("""
            CREATE TABLE IF NOT EXISTS orders (
              id INTEGER PRIMARY KEY AUTOINCREMENT,
              user_id INTEGER NOT NULL,
              product_id INTEGER NOT NULL,
              quantity INTEGER NOT NULL
            )
          """);

    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  static void createOrder(int userId, int productId, int qty) throws Exception {
    try (Connection c = DriverManager.getConnection(DB_URL);
        PreparedStatement ps = c.prepareStatement(
            "INSERT INTO orders (user_id, product_id, quantity) VALUES (?, ?, ?)")) {

      ps.setInt(1, userId);
      ps.setInt(2, productId);
      ps.setInt(3, qty);
      ps.executeUpdate();
    }
  }
}

/*
 * =========================
 * ORDER SERVICE
 * =========================
 */

public class OrderService {

  static ServiceConfig orderCfg;
  static RemoteService productSvc;
  static RemoteService userSvc;

  public static void main(String[] args) throws Exception {
    if (args.length < 1) {
      System.err.println("Usage: java OrderService <config.json>");
      System.exit(1);
    }

    String json = readFile(args[0]);

    orderCfg = parseService(json, "OrderService");
    productSvc = parseRemote(json, "ProductService");
    userSvc = parseRemote(json, "UserService");

    HttpServer server = HttpServer.create(
        new InetSocketAddress(orderCfg.ip, orderCfg.port), 0);

    server.setExecutor(Executors.newFixedThreadPool(20));
    server.createContext("/order", new OrderHandler());
    server.start();

    System.out.println("OrderService running on " +
        orderCfg.ip + ":" + orderCfg.port);
  }

  /*
   * =========================
   * HANDLER
   * =========================
   */

  static class OrderHandler implements HttpHandler {

    @Override
    public void handle(HttpExchange ex) throws IOException {
      try {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod()))
          throw new IllegalArgumentException();

        String body = readBody(ex);

        int userId = getInt(body, "user_id");
        int productId = getInt(body, "product_id");
        int qty = getInt(body, "quantity");

        if (qty <= 0)
          throw new IllegalArgumentException();

        HttpClient.get(
            "http://" + userSvc.ip + ":" + userSvc.port + "/user/" + userId,
            200);

        String productJson = HttpClient.get(
            "http://" + productSvc.ip + ":" + productSvc.port + "/product/" + productId,
            200);

        int available = getInt(productJson, "quantity");
        if (available < qty)
          throw new IllegalStateException("409");

        String update = """
            {
              "command": "update",
              "id": %d,
              "quantity": %d
            }
            """.formatted(productId, available - qty);

        HttpClient.post(
            "http://" + productSvc.ip + ":" + productSvc.port + "/product",
            update,
            200);

        OrderDatabase.createOrder(userId, productId, qty);

        sendStatus(ex, 200);

      } catch (IllegalArgumentException e) {
        sendStatus(ex, 400);
      } catch (IllegalStateException e) {
        sendStatus(ex, Integer.parseInt(e.getMessage()));
      } catch (Exception e) {
        e.printStackTrace();
        sendStatus(ex, 500);
      }
    }
  }

  /*
   * =========================
   * UTIL
   * =========================
   */

  static void sendStatus(HttpExchange ex, int code) throws IOException {
    ex.sendResponseHeaders(code, -1);
    ex.close();
  }

  static String readBody(HttpExchange ex) throws IOException {
    try (BufferedReader br = new BufferedReader(
        new InputStreamReader(ex.getRequestBody(), StandardCharsets.UTF_8))) {

      StringBuilder sb = new StringBuilder();
      String l;
      while ((l = br.readLine()) != null)
        sb.append(l);
      return sb.toString();
    }
  }

  static int getInt(String json, String key) {
    int i = json.indexOf("\"" + key + "\"");
    if (i == -1)
      throw new IllegalArgumentException();
    int c = json.indexOf(":", i);
    int e = Math.min(
        json.indexOf(",", c) == -1 ? json.length() : json.indexOf(",", c),
        json.indexOf("}", c));
    return Integer.parseInt(json.substring(c + 1, e).trim());
  }

  static String readFile(String path) throws IOException {
    return new String(
        java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(path)),
        StandardCharsets.UTF_8);
  }

  static ServiceConfig parseService(String json, String name) {
    ServiceConfig c = new ServiceConfig();
    String b = block(json, name);
    c.ip = value(b, "ip");
    c.port = Integer.parseInt(value(b, "port"));
    return c;
  }

  static RemoteService parseRemote(String json, String name) {
    RemoteService r = new RemoteService();
    String b = block(json, name);
    r.ip = value(b, "ip");
    r.port = Integer.parseInt(value(b, "port"));
    return r;
  }

  static String block(String json, String name) {
    int i = json.indexOf("\"" + name + "\"");
    int s = json.indexOf("{", i);
    int e = json.indexOf("}", s);
    return json.substring(s + 1, e);
  }

  static String value(String b, String k) {
    for (String e : b.split(",")) {
      String[] kv = e.split(":");
      if (kv[0].replace("\"", "").trim().equals(k))
        return kv[1].replace("\"", "").trim();
    }
    throw new RuntimeException();
  }
}
