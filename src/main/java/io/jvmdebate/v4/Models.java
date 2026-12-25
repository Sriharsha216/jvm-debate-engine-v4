package io.jvmdebate.v4;

import com.google.gson.*;
import io.jvmdebate.client.*;
import io.jvmdebate.client.StreamingOllamaClient.*;
import io.jvmdebate.concurrency.Deadline;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

public final class Models implements AutoCloseable {
  final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
  private final StreamingOllamaClient client;
  final URI host;
  final boolean demo;
  final int slots;
  final Resources resources = new Resources();

  Models(String base, boolean demo, int slots) {
    this.host = URI.create(base);
    if (!"http".equals(host.getScheme())
        || !List.of("localhost", "127.0.0.1", "[::1]").contains(host.getHost())
        || host.getRawUserInfo() != null)
      throw new IllegalArgumentException("Use a loopback Ollama address");
    if (slots < 1 || slots > 8) throw new IllegalArgumentException("Set slots from 1 to 8");
    this.demo = demo;
    this.slots = slots;
    client =
        new StreamingOllamaClient(
            http,
            host.resolve("/api/generate"),
            new InferenceLimiter(slots),
            () -> resources.sample().blocked(),
            Duration.ofMillis(75),
            1.3);
  }

  Map<String, String> installed() throws Exception {
    if (demo) return Map.of("fixture", "synthetic");
    var request =
        HttpRequest.newBuilder(host.resolve("/api/tags"))
            .timeout(Duration.ofSeconds(4))
            .GET()
            .build();
    var resp = http.send(request, HttpResponse.BodyHandlers.ofString());
    if (resp.statusCode() != 200) throw new IOException("Model list HTTP " + resp.statusCode());
    var m = new TreeMap<String, String>();
    for (var x : JsonParser.parseString(resp.body()).getAsJsonObject().getAsJsonArray("models")) {
      var obj = x.getAsJsonObject();
      m.put(obj.get("name").getAsString(), obj.get("digest").getAsString());
    }
    return m;
  }

  Generation generate(Engine.Query q, String role, Request request, Deadline d)
      throws InterruptedException {
    if (!demo && (q.type().equals("CLAIM") || OutputRules.paired(q,role))) {
      boolean vote=q.type().equals("CLAIM");
      return OutputRules.decode(client.generate(request,d,vote?OutputRules.VOTE:OutputRules.PAIR),vote);
    }
    if (!demo && Guided.active(q)) {
      return Guided.decode(q.type(), client.generate(request, d, Guided.schema(q.type())));
    }
    if (!demo) return client.generate(request, d);
    long delay =
        switch (role) {
          case "proposer" -> 130;
          case "synthesizer" -> 100;
          default -> 80;
        };
    Thread.sleep(Math.min(delay, d.remainingMillis()));
    if (d.expired())
      return new Generation(Status.DEADLINE, "", -1, -1, 0, delay, "Fixture timeout");
    boolean trap = q.question().equals("18 + 24") && !role.equals("synthesizer");
    String answer =
        switch (q.type()) {
          case "CLAIM" -> "TRUE";
          case "TEXT" -> OutputRules.paired(q,role)
              ? "This is a simulated response. Run local models for real inference."
              : "Simulated " + role + " response. Switch to local Ollama for a real answer.";
          case "CHOICE" -> "FINAL: A";
          case "NUMERIC" ->
              "FINAL: " + (trap ? "41" : Evidence.arithmetic(q.question()).orElse("0"));
          default -> "Simulated " + role + " response. Switch to local Ollama for a real answer.";
        };
    return new Generation(Status.COMPLETE, answer, -1, -1, 0, delay, "SYNTHETIC");
  }

  public void close() {
    http.close();
  }
}
