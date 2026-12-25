package io.jvmdebate.v4;

import io.jvmdebate.telemetry.ResearchJfrRecorder;
import java.nio.file.*;
import java.util.*;

public final class App {
  static final String DEFAULT = "qwen2.5:0.5b";
  static final String HOST = "http://127.0.0.1:11434";
  static final Set<String> ARGS =
      Set.of(
          "demo",
          "model",
          "verifier",
          "question",
          "type",
          "policy",
          "seed",
          "deadline",
          "tokens",
          "reference",
          "source",
          "jfr",
          "router",
          "slots",
          "port",
          "out",
          "data",
          "policies",
          "reps",
          "limit",
          "batch",
          "host");

  static Map<String, String> parse(String[] args) {
    var opts = new TreeMap<String, String>();
    for (int i = 1; i < args.length; i++) {
      if (!args[i].startsWith("--")) throw new IllegalArgumentException("Use --name value");
      String key = args[i].substring(2);
      if (!ARGS.contains(key) || opts.containsKey(key))
        throw new IllegalArgumentException("Unknown or duplicate option " + key);
      if (key.equals("demo")) opts.put(key, "true");
      else if (++i < args.length) opts.put(key, args[i]);
      else throw new IllegalArgumentException("Missing value " + key);
    }
    return opts;
  }

  public static void main(String[] args) throws Exception {
    String command = args.length == 0 ? "serve" : args[0];
    if (command.equals("help") || command.equals("--help")) {
      System.out.println(
          """
          JVM Debate Engine 4.0.0 | JDK 25 --enable-preview
          catalog
          inspect --question "A heap requires unique keys."
          ask --type CLAIM --question "A heap requires unique keys" --policy VERIFIED
          serve [--demo] [--port 8080] [--slots 1]
          metrics --jfr existing.jfr
          ask --question "18 + 24" --type NUMERIC --policy GUIDED
          bench --data datasets/v4-smoke.json --out results/v4/first --policies SINGLE,VERIFIED,ADAPTIVE
          Shared options: --model qwen2.5:0.5b --verifier smollm2:135m --deadline 60000 --tokens 1024 --seed 42
          Optional: --jfr path.jfr --router weights.json
          """);
      return;
    }
    var opt = parse(args);
    if(command.equals("catalog")){
      System.out.println(Bench.JSON.toJson(ClaimVerifier.catalog())); return;
    }
    if(command.equals("inspect")){
      if(!opt.containsKey("question"))throw new IllegalArgumentException("Supply --question");
      System.out.println(Bench.JSON.toJson(ClaimVerifier.inspect(opt.get("question")))); return;
    }
    boolean demo = opt.containsKey("demo");
    var model = demo ? "fixture" : opt.getOrDefault("model", DEFAULT);
    var q =
        new Engine.Query(
            opt.getOrDefault("question", "18 + 24"),
            opt.getOrDefault("type", "NUMERIC"),
            Engine.Policy.valueOf(opt.getOrDefault("policy", "ADAPTIVE")),
            model,
            demo ? "fixture" : opt.getOrDefault("verifier", model),
            number(opt, "deadline", 60000),
            number(opt, "tokens", 1024),
            number(opt, "seed", 42),
            opt.get("reference"),
            opt.get("source"));
    var router = opt.containsKey("router") ? Router.load(Path.of(opt.get("router"))) : null;
    Path jfr = opt.containsKey("jfr") ? Path.of(opt.get("jfr")) : null;
    if (command.equals("metrics")) {
      if (jfr == null) throw new IllegalArgumentException("Supply --jfr existing.jfr");
      var metrics = new io.jvmdebate.telemetry.JfrMetricsExtractor().extract(jfr);
      var safe = new TreeMap<String, Object>();
      for (var component : metrics.getClass().getRecordComponents()) {
        Object value = component.getAccessor().invoke(metrics);
        if (!(value instanceof Double x) || Double.isFinite(x))
          safe.put(component.getName(), value);
      }
      System.out.println(Bench.JSON.toJson(safe));
      return;
    }
    if (jfr != null && Files.exists(jfr))
      throw new IllegalArgumentException("Choose a new JFR file");
    try (var models = new Models(opt.getOrDefault("host", HOST), demo, number(opt, "slots", 1));
        var rec = jfr == null ? null : new ResearchJfrRecorder(jfr)) {
      switch (command) {
        case "ask" ->
            System.out.println(
                Bench.JSON.toJson(new Engine(models, new Engine.History(), router).run(q)));
        case "bench" -> {
          var rows =
              Bench.run(
                  models,
                  q,
                  router,
                  Path.of(opt.getOrDefault("data", "datasets/v4-smoke.json")),
                  Path.of(opt.getOrDefault("out", "results/v4/" + UUID.randomUUID())),
                  List.of(opt.getOrDefault("policies", "SINGLE,VERIFIED,ADAPTIVE").split(",")),
                  number(opt, "reps", 1),
                  number(opt, "limit", Integer.MAX_VALUE),
                  number(opt, "batch", Integer.MAX_VALUE),
                  System.out::println);
          System.out.println(Bench.JSON.toJson(Bench.summary(rows)));
        }
        case "serve" -> new Dashboard(models, q, router).listen(number(opt, "port", 8080));
        default -> throw new IllegalArgumentException("Unknown command. Run help.");
      }
    }
  }

  static int number(Map<String, String> opts, String name, int fallback) {
    return Integer.parseInt(opts.getOrDefault(name, "" + fallback));
  }
}
