package io.jvmdebate.v4;

import static java.nio.file.StandardOpenOption.*;

import com.google.gson.*;
import io.jvmdebate.agents.MultiPersonaDebateEngine;
import io.jvmdebate.benchmark.*;
import io.jvmdebate.evaluation.*;
import io.jvmdebate.prediction.VarianceAwarePredictor.SavedStatistics;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.function.Consumer;

final class Bench {
  static final Gson JSON = new GsonBuilder().disableHtmlEscaping().create();

  record Plan(
      String version,
      String mode,
      String dataHash,
      String model,
      String verifier,
      Map<String, String> digests,
      int slots,
      long deadlineMs,
      int tokens,
      int seed,
      int repetitions,
      int limit,
      List<String> policies,
      String routerHash,
      String javaVersion,
      String os,
      int processors,
      int requestedThreads) {}

  record Trial(
      String uid,
      String planHash,
      String created,
      String questionId,
      String dataset,
      String promptHash,
      String strategy,
      int rep,
      int seed,
      String expected,
      String extracted,
      boolean valid,
      boolean correct,
      boolean onTime,
      boolean timelyCorrect,
      boolean falseConsensus,
      long ms,
      Object trace,
      Map<String, Engine.Stats> history,
      Map<String, SavedStatistics> legacy) {}

  record Task(BenchmarkQuestion q, int rep, String strategy, int seed) {}

  record Point(int n, int correct, int timely, double meanMs) {}

  static String hash(String value) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception ex) {
      throw new IllegalStateException(ex);
    }
  }

  static void atomic(Path file, String data) throws Exception {
    Path tmp = Files.createTempFile(file.getParent(), ".write-", ".tmp");
    try {
      Files.writeString(tmp, data, WRITE, TRUNCATE_EXISTING, SYNC);
      Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(tmp);
    }
  }

  static List<Task> schedule(
      List<BenchmarkQuestion> data, List<String> policies, int seed, int reps) {
    List<Task> tasks = new ArrayList<>();
    for (int i = 0; i < reps; i++) {
      var rng = new Random((long) seed + i);
      var batch = new ArrayList<>(data);
      Collections.shuffle(batch, rng);
      for (var q : batch) {
        var order = new ArrayList<>(policies);
        Collections.shuffle(order, rng);
        for (String s : order) tasks.add(new Task(q, i + 1, s, seed + i));
      }
    }
    return tasks;
  }

  static List<Trial> run(
      Models models,
      Engine.Query template,
      Router router,
      Path dataset,
      Path dir,
      List<String> policies,
      int reps,
      int limit,
      int batch,
      Consumer<String> log) throws Exception {
    return run(models, template, router, dataset, dir, policies,
        reps, limit, batch, log, models.resources::sample);
  }

  static List<Trial> run(
      Models models,
      Engine.Query template,
      Router router,
      Path dataset,
      Path dir,
      List<String> policies,
      int reps,
      int limit,
      int batch,
      Consumer<String> log,
      java.util.function.Supplier<Resources.Snapshot> resources)
      throws Exception {
    if (reps < 1
        || reps > 100
        || limit < 1
        || batch < 1
        || policies.isEmpty()
        || new HashSet<>(policies).size() != policies.size())
      throw new IllegalArgumentException("Invalid plan");
    var data = new DatasetLoader().load(dataset).stream().limit(limit).toList();
    var installed = models.installed();
    var digests = new TreeMap<String, String>();
    for (String name : List.of(template.model(), template.verifier())) {
      if (!installed.containsKey(name))
        throw new IllegalArgumentException("Missing local model: " + name);
      digests.put(name, installed.get(name));
    }
    Map<String, MultiPersonaDebateEngine> old = new TreeMap<>();
    for (String s : policies) {
      if (s.startsWith("V3_")) {
        if (models.demo
            || !models.host.toString().equals("http://127.0.0.1:11434")
            || !template.model().equals("llama3.2:1b")
            || template.tokens() != 1024)
          throw new IllegalArgumentException(
              "V3 requires live 127.0.0.1:11434, llama3.2:1b primary, 1024 tokens");
        old.put(s, new MultiPersonaDebateEngine(BenchmarkStrategy.valueOf(s.substring(3))));
      } else Engine.Policy.valueOf(s);
    }
    if (policies.contains("LEARNED")) {
      if (router == null) throw new IllegalArgumentException("Missing --router");
      router.check(template.model(), template.verifier());
      for (var q : data)
        if (router.trainIds().contains(q.id())
            || router.trainPrompts().contains(hash(q.question().strip())))
          throw new IllegalArgumentException("Training overlap: " + q.id());
    }
    var schedule = schedule(data, policies, template.seed(), reps);
    var plan =
        new Plan(
            "4.1.0",
            models.demo ? "DEMO" : "LIVE",
            hash(Files.readString(dataset)),
            template.model(),
            template.verifier(),
            digests,
            models.slots,
            template.deadlineMs(),
            template.tokens(),
            template.seed(),
            reps,
            data.size(),
            policies,
            hash(JSON.toJson(router)),
            System.getProperty("java.version"),
            System.getProperty("os.name"),
            Runtime.getRuntime().availableProcessors(),
            Integer.getInteger("jvmdebate.threads", 0));
    Files.createDirectories(dir);
    try (var lockFile = FileChannel.open(dir.resolve(".lock"), CREATE, WRITE);
        var lock = lockFile.tryLock()) {
      if (lock == null) throw new IllegalStateException("Experiment is already running");
      Path manifest = dir.resolve("plan.json");
      if (Files.exists(manifest)) {
        if (!plan.equals(JSON.fromJson(Files.readString(manifest), Plan.class)))
          throw new IllegalArgumentException("Experiment plan mismatch. Use a new directory.");
      } else atomic(manifest, JSON.toJson(plan));
      Path rows = Files.createDirectories(dir.resolve("rows"));
      String planHash = hash(Files.readString(manifest));
      try (var paths = Files.list(rows)) {
        List<String> files =
            paths
                .map(f -> f.getFileName().toString())
                .filter(f -> f.endsWith(".json"))
                .sorted()
                .toList();
        if (files.size() > schedule.size())
          throw new IllegalStateException("Unexpected checkpoint after scheduled rows");
        for (int i = 0; i < files.size(); i++) {
          String expected = String.format(Locale.ROOT, "%06d.json", i + 1);
          if (!expected.equals(files.get(i)))
            throw new IllegalStateException("Missing checkpoint " + expected);
        }
      }
      List<Trial> out = new ArrayList<>();
      var history = new Engine.History();
      var engine = new Engine(models::generate, history, resources, router, models.demo ? "DEMO" : "LIVE", models.slots);
      int added = 0;
      for (int i = 0; i < schedule.size(); i++) {
        Task task = schedule.get(i);
        var q = task.q();
        var strategy = task.strategy();
        String uid = String.format(Locale.ROOT, "%06d", i + 1);
        Path path = rows.resolve(uid + ".json");
        if (Files.exists(path)) {
          if (added != 0) throw new IllegalStateException("Gap before " + uid);
          var row = JSON.fromJson(Files.readString(path), Trial.class);
          if (!uid.equals(row.uid)
              || !planHash.equals(row.planHash)
              || !q.expectedAnswer().equals(row.expected)
              || !hash(q.question().strip()).equals(row.promptHash)
              || !q.id().equals(row.questionId)
              || !strategy.equals(row.strategy)
              || row.rep != task.rep
              || row.seed != task.seed) throw new IllegalStateException("Mismatched row " + uid);
          out.add(row);
          history.restore(row.history);
          if (old.containsKey(strategy)) old.get(strategy).restorePredictorState(row.legacy);
          continue;
        }
        if (added >= batch) break;
        long ms;
        boolean timely;
        String answer;
        Object trace;
        boolean falseConsensus = false;
        Map<String, SavedStatistics> legacy = Map.of();
        if (old.containsKey(strategy)) {
          var base = old.get(strategy);
          var v = base.debate(q.inferencePrompt(), template.deadlineMs(), task.seed(), uid);
          trace = v;
          answer = v.finalAnswer();
          ms = v.elapsedMs();
          timely = v.deadlineMet();
          legacy = base.exportPredictorState();
        } else {
          // The only benchmark data entering the inference engine are prompt and answer format.
          var req =
              new Engine.Query(
                  q.question(),
                  q.answerType(),
                  Engine.Policy.valueOf(strategy),
                  template.model(),
                  template.verifier(),
                  template.deadlineMs(),
                  template.tokens(),
                  task.seed(),
                  "",
                  "");
          var v = engine.run(req);
          trace = v;
          answer = v.answer();
          ms = v.elapsedMs();
          timely = v.onTime();
          var pair =
              v.calls().stream()
                  .filter(c -> c.role().equals("proposer") || c.role().equals("independent"))
                  .filter(c -> !c.key().isBlank())
                  .toList();
          falseConsensus =
              pair.size() == 2
                  && pair.get(0).key().equals(pair.get(1).key())
                  && !new AnswerEvaluator().evaluate(q, pair.getFirst().text()).correct();
        }
        var grade = new AnswerEvaluator().evaluate(q, answer);
        var row =
            new Trial(
                uid,
                planHash,
                Instant.now().toString(),
                q.id(),
                q.dataset(),
                hash(q.question().strip()),
                strategy,
                task.rep,
                task.seed,
                q.expectedAnswer(),
                grade.extractedAnswer(),
                grade.valid(),
                grade.correct(),
                timely,
                grade.correct() && timely,
                falseConsensus,
                ms,
                trace,
                history.snapshot(),
                legacy);
        atomic(path, JSON.toJson(row));
        added++;
        out.add(row);
        log.accept(
            String.format(
                Locale.ROOT,
                "%d/%d %s %s  %d ms  %s",
                i + 1,
                schedule.size(),
                q.id(),
                strategy,
                ms,
                grade.correct() ? "correct" : "miss"));
      }
      StringBuilder csv =
          new StringBuilder(
              "index,question_id,dataset,strategy,repetition,seed,valid,correct,on_time,timely_correct,false_consensus,latency_ms\n");
      for (var r : out)
        csv.append(
                String.join(
                    ",",
                    r.uid,
                    quote(r.questionId),
                    quote(r.dataset),
                    r.strategy,
                    "" + r.rep,
                    "" + r.seed,
                    "" + r.valid,
                    "" + r.correct,
                    "" + r.onTime,
                    "" + r.timelyCorrect,
                    "" + r.falseConsensus,
                    "" + r.ms))
            .append('\n');
      atomic(dir.resolve("runs.csv"), csv.toString());
      atomic(dir.resolve("summary.json"), JSON.toJson(summary(out)));
      log.accept(
          out.size() == schedule.size()
              ? "Experiment complete"
              : "Batch committed. Repeat with the same plan to resume.");
      return out;
    }
  }

  static String quote(String text) {
    return "\"" + (text.matches("^[=+@-].*") ? "'" : "") + text.replace("\"", "\"\"") + "\"";
  }

  static Map<String, Point> summary(List<Trial> rows) {
    Map<String, Point> points = new LinkedHashMap<>();
    for (var r : rows) {
      var p = points.getOrDefault(r.strategy, new Point(0, 0, 0, 0));
      points.put(
          r.strategy,
          new Point(
              p.n + 1,
              p.correct + (r.correct ? 1 : 0),
              p.timely + (r.timelyCorrect ? 1 : 0),
              (p.meanMs * p.n + r.ms) / (p.n + 1)));
    }
    return points;
  }
}
