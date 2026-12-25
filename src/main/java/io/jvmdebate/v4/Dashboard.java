package io.jvmdebate.v4;

import com.google.gson.*;
import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

final class Dashboard {
  final Models models;
  final Engine.Query defaults;
  final Router router;
  final Engine engine;
  final Semaphore busy;
  final int capacity;
  final Map<String, String> files =
      Map.of("/", "index.html", "/styles.css", "styles.css", "/app.js", "app.js");

  Dashboard(Models m, Engine.Query q, Router r) {
    models = m;
    capacity = Math.min(8,2*m.slots);
    busy = new Semaphore(capacity,true);
    defaults = q;
    router = r;
    engine = new Engine(m, new Engine.History(), r);
  }

  void listen(int port) throws Exception {
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 32);
    server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    server.createContext("/", this::handle);
    server.start();
    Runtime.getRuntime().addShutdownHook(new Thread(() -> server.stop(0)));
    System.out.printf(
        "JVM Debate Engine V4 • %s • http://127.0.0.1:%d/%n",
        models.demo ? "DEMO" : "LIVE", server.getAddress().getPort());
    new CountDownLatch(1).await();
  }

  void handle(HttpExchange x) throws IOException {
    try {
      dispatch(x);
    } catch (JsonParseException | IllegalArgumentException | NullPointerException ex) {
      json(x, 400, Map.of("error", String.valueOf(ex.getMessage())));
    } catch (Exception e) {
      json(
          x,
          503,
          Map.of(
              "error",
              "Inference unavailable. Check the local Ollama service and installed models."));
    } finally {
      x.close();
    }
  }

  private void dispatch(HttpExchange x) throws Exception {
    String path = x.getRequestURI().getPath();
    int port = x.getLocalAddress().getPort();
    String host = x.getRequestHeaders().getFirst("Host"),
        origin = x.getRequestHeaders().getFirst("Origin");
    if (!Set.of("127.0.0.1:" + port, "localhost:" + port).contains(host)
        || (origin != null && !origin.equals("http://" + host))) {
      json(x, 403, Map.of("error", "Local requests only"));
      return;
    }
    if (x.getRequestMethod().equals("GET")) {
      if (files.containsKey(path)) {
        var resource = "/v4/" + files.get(path);
        try (var in = getClass().getResourceAsStream(resource)) {
          if (in == null) {
            json(x, 404, Map.of("error", "Asset missing"));
            return;
          }
          send(
              x,
              200,
              path.endsWith(".js")
                  ? "text/javascript"
                  : path.endsWith(".css") ? "text/css" : "text/html",
              in.readAllBytes());
          return;
        }
      }
      if (path.equals("/api/catalog")) {json(x,200,ClaimVerifier.catalog());return;}
      if (path.equals("/api/status")) {
        Map<String, String> inventory;
        boolean ready;
        try {
          inventory = models.installed();
          ready = true;
        } catch (Exception ex) {
          inventory = Map.of();
          ready = false;
        }
        json(
            x,
            200,
            Map.of(
                "mode",
                models.demo ? "DEMO" : "LIVE",
                "connected",
                ready,
                "models",
                inventory.keySet(),
                "defaults",
                defaults,
                "resources",
                models.resources.sample(),
                "router",
                router != null,
                "maxActiveDebates", capacity,
                "slots",
                models.slots));
        return;
      }
      if (path.equals("/api/health")) {
        json(x, 200, Map.of("version", "4.0.0", "demo", models.demo));
        return;
      }
    }
    if (x.getRequestMethod().equals("POST")
        && Set.of("/api/ask", "/api/benchmark").contains(path)) {
      String content = x.getRequestHeaders().getFirst("Content-Type");
      if (content == null || !content.split(";")[0].strip().equalsIgnoreCase("application/json")) {
        json(x, 415, Map.of("error", "Use application/json"));
        return;
      }
      if (!busy.tryAcquire()) {
        x.getResponseHeaders().set("Retry-After","2");
        json(x,429,Map.of("error","All debate slots are busy. Please retry shortly.","capacity",capacity));
        return;
      }
      try {
        var bytes = x.getRequestBody().readNBytes(16385);
        if (bytes.length > 16384) {
          json(x, 413, Map.of("error", "Request too large"));
          return;
        }
        var input = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
        if (!input.isJsonObject()) throw new IllegalArgumentException("Object expected");
        JsonObject o = Bench.JSON.toJsonTree(defaults).getAsJsonObject();
        input
            .getAsJsonObject()
            .entrySet()
            .forEach(
                e -> {
                  if (!o.has(e.getKey()))
                    throw new IllegalArgumentException("Unknown field " + e.getKey());
                  o.add(e.getKey(), e.getValue());
                });
        var q = Bench.JSON.fromJson(o, Engine.Query.class);
        var names = models.installed().keySet();
        if (!names.contains(q.model()) || !names.contains(q.verifier()))
          throw new IllegalArgumentException("Select installed models");
        if (path.endsWith("/ask")) json(x, 200, engine.run(q));
        else {
          var arena = new Engine(models, new Engine.History(), null);
          List<Engine.Result> runs = new ArrayList<>();
          for (var p :
              List.of(Engine.Policy.SINGLE, Engine.Policy.VERIFIED, Engine.Policy.ADAPTIVE)) {
            runs.add(
                arena.run(
                    new Engine.Query(
                        q.question(),
                        q.type(),
                        p,
                        q.model(),
                        q.verifier(),
                        q.deadlineMs(),
                        q.tokens(),
                        q.seed(),
                        q.reference(),
                        q.source())));
          }
          json(x, 200, runs);
        }
      } finally {
        busy.release();
      }
      return;
    }
    json(x, 404, Map.of("error", "Unknown endpoint"));
  }

  static void json(HttpExchange x, int status, Object data) throws IOException {
    send(x, status, "application/json", Bench.JSON.toJson(data).getBytes(StandardCharsets.UTF_8));
  }

  static void send(HttpExchange x, int status, String type, byte[] bytes) throws IOException {
    var h = x.getResponseHeaders();
    h.set("Content-Type", type + "; charset=utf-8");
    h.set("Cache-Control", "no-store");
    h.set("X-Content-Type-Options", "nosniff");
    h.set(
        "Content-Security-Policy",
        "default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'; base-uri"
            + " 'none'; object-src 'none'");
    x.sendResponseHeaders(status, bytes.length);
    try (var out = x.getResponseBody()) {
      out.write(bytes);
    }
  }
}
