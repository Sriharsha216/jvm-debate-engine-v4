package io.jvmdebate.v4;

import static io.jvmdebate.v4.Engine.*;
import static org.junit.jupiter.api.Assertions.*;

import io.jvmdebate.benchmark.DatasetLoader;
import io.jvmdebate.client.StreamingOllamaClient.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EngineTest {
  static final Resources.Snapshot fine = new Resources.Snapshot(4096, -1, .3, -1, .2, "NORMAL");

  Query sample(Policy p) {
    return new Query("Value of x?", "NUMERIC", p, "model1", "model2", 60000, 1024, 42, "", "");
  }

  Engine fake(Generate g) {
    return new Engine(g, new History(), () -> fine, null, "TEST", 2);
  }

  Generation response(String value) {
    return new Generation(Status.COMPLETE, "FINAL: " + value, 10, 4, 3, 10, "stop");
  }

  @Test
  void arithmeticIsNarrowAndExact() {
    assertEquals("42", Evidence.arithmetic("What is (3 + 4) × 6?").orElseThrow());
    assertEquals("0.3", Evidence.arithmetic("0.1 + 0.2").orElseThrow());
    for (String s :
        List.of("1/3", "1/0", "7 + 2 apples", "1 0+2", "3*4 junk", "42", "1e99+3", "(4+3", "2^10"))
      assertTrue(Evidence.arithmetic(s).isEmpty(), s);
  }

  @Test
  void detectsSharedErrorAndAbstains() throws Exception {
    var q = new Query("18 + 24", "NUMERIC", Policy.VERIFIED, "a", "a", 60000, 1024, 42, "", "");
    var r = fake((q1, n, req, d) -> response("41")).run(q);
    assertEquals("FALSE_CONSENSUS", r.consensus());
    assertEquals("ABSTAIN_CONFLICT", r.status());
    assertTrue(r.answer().isEmpty());
    assertEquals(4, r.calls().size());
    assertTrue(r.sameModel());
  }

  @Test
  void evidenceWinsEvenIfMinority() throws Exception {
    var q = new Query("18 + 24", "NUMERIC", Policy.VERIFIED, "a", "b", 60000, 1024, 42, "", "");
    var r = fake((q1, n, req, d) -> response(n.equals("critic") ? "42" : "41")).run(q);
    assertEquals("42", r.key());
    assertEquals("FALSE_CONSENSUS", r.consensus());
    assertEquals("MATCH", r.evidenceStatus());
  }

  @Test
  void noEvidenceMeansNoClaim() throws Exception {
    var r = fake((q, n, req, d) -> response("7")).run(sample(Policy.ADAPTIVE));
    assertEquals("UNVERIFIED_AGREEMENT", r.consensus());
    assertEquals("UNCHECKED", r.evidenceStatus());
    assertEquals(3, r.calls().size());
  }

  @Test
  void blindedPeerAndNoReferenceInPrompts() throws Exception {
    var q =
        new Query(
            "Mystery number",
            "NUMERIC",
            Policy.VERIFIED,
            "a",
            "b",
            60000,
            1024,
            2,
            "853621",
            "secret ledger");
    var prompts = new ConcurrentHashMap<String, String>();
    var r =
        fake((q1, n, req, d) -> {
              prompts.put(n, req.prompt());
              return response("104");
            })
            .run(q);
    assertFalse(prompts.get("independent").contains("104"));
    assertTrue(prompts.get("critic").contains("104"));
    assertFalse(prompts.toString().contains("853621"));
    assertFalse(prompts.toString().contains("secret ledger"));
    assertTrue(r.answer().isEmpty());
  }

  @Test
  void virtualReviewersOverlap() throws Exception {
    var latch = new CountDownLatch(2);
    AtomicInteger counter = new AtomicInteger();
    var r =
        fake((q, n, req, d) -> {
              if (n.equals("critic") || n.equals("independent")) {
                latch.countDown();
                if (Thread.currentThread().isVirtual() && latch.await(3, TimeUnit.SECONDS))
                  counter.incrementAndGet();
              }
              return response("5");
            })
            .run(sample(Policy.VERIFIED));
    assertEquals(2, counter.get());
    assertEquals(4, r.calls().size());
  }

  @Test
  void neverExposePartialSynthesis() throws Exception {
    var r =
        fake((q, n, req, d) ->
                n.equals("synthesizer")
                    ? new Generation(Status.TRUNCATED, "FINAL: 9", 4, 20, 20, 220, "length")
                    : response("12"))
            .run(sample(Policy.VERIFIED));
    assertEquals("12", r.key());
    assertTrue(r.calls().getLast().text().isBlank());
  }

  @Test
  void adaptiveHonorsColdStartAndReservation() throws Exception {
    var q = new Query("How many?", "NUMERIC", Policy.ADAPTIVE, "a", "b", 20000, 1024, 34, "", "");
    var r = fake((q1, n, req, d) -> response("1")).run(q);
    assertEquals("PREDICTED_TIMEOUT", r.status());
    assertEquals(1, r.calls().size());
  }

  @Test
  void lowTokensStopOptionalRoles() throws Exception {
    var q = new Query("How many?", "NUMERIC", Policy.VERIFIED, "a", "b", 20000, 50, 34, "", "");
    var r = fake((q1, n, req, d) -> response("1")).run(q);
    assertEquals("TOKEN_LIMIT", r.status());
    assertTrue(r.reservedTokens() <= 50);
  }

  @Test
  void noInferenceAtCriticalMemory() throws Exception {
    var e =
        new Engine(
            (q, n, req, d) -> {
              throw new AssertionError();
            },
            new History(),
            () -> new Resources.Snapshot(10, -1, .8, -1, .2, "CRITICAL"),
            null,
            "TEST",
            1);
    assertEquals("MEMORY_CRITICAL", e.run(sample(Policy.SINGLE)).status());
  }

  @Test
  void cgroupFallsBackWhenUnlimited(@TempDir Path dir) throws Exception {
    Files.writeString(dir.resolve("memory.max"), "max");
    assertEquals(-1, Resources.headroom(dir));
    Files.writeString(dir.resolve("memory.max"), "500");
    Files.writeString(dir.resolve("memory.current"), "400");
    assertEquals(100, Resources.headroom(dir));
  }

  @Test
  void exactStateSurvivesRoundTrip() {
    var a = new History();
    a.observe("x", 162);
    a.observe("x", 2367);
    var b = new History();
    b.restore(a.snapshot());
    assertEquals(a.estimate("x"), b.estimate("x"));
    a.observe("x", 1927);
    b.observe("x", 1927);
    assertEquals(a.snapshot(), b.snapshot());
    assertThrows(IllegalArgumentException.class, () -> b.restore(Map.of("x", new Stats(-5, 0, 2))));
  }

  @Test
  void learnedPolicyUsesOnlyConfiguredModels() throws Exception {
    var r =
        new Router(
            1,
            List.of("other"),
            List.of("other"),
            "model1",
            "model2",
            new double[] {-.5, 0, 0, 0, 0, 0});
    var e = new Engine((q, n, req, d) -> response("36"), new History(), () -> fine, r, "TEST", 2);
    assertEquals("LOW_GAIN", e.run(sample(Policy.LEARNED)).status());
    assertThrows(IllegalArgumentException.class, () -> r.check("other", "model2"));
  }

  @Test
  void completedRowsAreStableAndPlansAreGuarded(@TempDir Path dir) throws Exception {
    var data = dir.resolve("fixture.json");
    Files.writeString(data, """
        [
          {
            "id":"math-1",
            "dataset":"V4-Sanity",
            "question":"18 + 24",
            "answerType":"NUMERIC",
            "expectedAnswer":"42"
          }
        ]
        """);
    try (var m = new Models(App.HOST, true, 1)) {
      var q =
          new Query("n", "NUMERIC", Policy.SINGLE, "fixture", "fixture", 60000, 1024, 42, "", "");
      var policies = List.of("SINGLE", "VERIFIED");
      var first = Bench.run(m, q, null, data, dir, policies, 1, 1, 1, s -> {}, () -> fine);
      var saved = Files.readString(dir.resolve("rows/000001.json"));
      var all = Bench.run(m, q, null, data, dir, policies, 1, 1, 2, s -> {}, () -> fine);
      assertEquals(2, all.size());
      assertEquals(first.getFirst().history(), all.getFirst().history());
      assertEquals(saved, Files.readString(dir.resolve("rows/000001.json")));
    assertTrue(all.stream().anyMatch(Bench.Trial::falseConsensus));
      assertThrows(
          IllegalArgumentException.class,
          () -> Bench.run(m, q, null, data, dir, policies, 2, 1, 1, s -> {}, () -> fine));
      Files.delete(dir.resolve("rows/000001.json"));
      assertThrows(
          IllegalStateException.class,
          () -> Bench.run(m, q, null, data, dir, policies, 1, 1, 1, s -> {}, () -> fine));
    }
  }

  @Test
  void routerTrainTestLeakageRejected(@TempDir Path dir) throws Exception {
    try (var m = new Models(App.HOST, true, 1)) {
      var q =
          new Query("n", "NUMERIC", Policy.LEARNED, "fixture", "fixture", 60000, 1024, 42, "", "");
      var r =
          new Router(1, List.of("math-1"), List.of("other"), "fixture", "fixture", new double[6]);
      assertThrows(
          IllegalArgumentException.class,
          () ->
              Bench.run(
                  m,
                  q,
                  r,
                  Path.of("datasets/v4-smoke.json"),
                  dir,
                  List.of("LEARNED"),
                  1,
                  1,
                  1,
                  s -> {}));
    }
  }

  @Test
  void allReleasedTestQuestionsLoad() throws Exception {
    var qs = new DatasetLoader().load(Path.of("datasets/test.json"));
    assertEquals(150, qs.size());
    assertEquals(
        1300, Files.readAllLines(Path.of("research-results/final-1300-runs.csv")).size() - 1);
  }

  @Test
  void malformedReferenceAndRemoteModelsRejected() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new Query(
                "test", "NUMERIC", Policy.SINGLE, "a", "b", 1000, 50, 1, "5\nFINAL: 6", "notes"));
    assertThrows(
        IllegalArgumentException.class,
        () -> new Query("q", "TEXT", Policy.SINGLE, "x:Cloud", "b", 1000, 50, 1, "", ""));
  }

  @Test
  void firstCandidateUsesCompletionTimeOfEarliestValidReview() throws Exception {
    var result =
        fake((q, role, r, d) -> {
              if (role.equals("proposer")) return response("invalid");
              if (role.equals("critic")) Thread.sleep(80);
              return response("11");
            })
            .run(sample(Policy.VERIFIED));
    assertEquals(
        result.calls().stream()
            .filter(c -> !c.key().isEmpty())
            .mapToLong(c -> c.startMs() + c.durationMs())
            .min()
            .orElseThrow(),
        result.firstUsableMs());
  }

  @Test
  void mixedBenchmarkFilesRejected(@TempDir Path dir) throws Exception {
    try (var m = new Models(App.HOST, true, 1)) {
      var q =
          new Query("n", "NUMERIC", Policy.SINGLE, "fixture", "fixture", 60000, 1024, 42, "", "");
      var data = Path.of("datasets/v4-smoke.json");
      var policies = List.of("SINGLE");
      Bench.run(m, q, null, data, dir, policies, 1, 1, 1, s -> {});
      var rowFile = dir.resolve("rows/000001.json");
      var row = com.google.gson.JsonParser.parseString(Files.readString(rowFile)).getAsJsonObject();
      row.addProperty("planHash", "other-plan");
      Files.writeString(rowFile, row.toString());
      assertThrows(
          IllegalStateException.class,
          () -> Bench.run(m, q, null, data, dir, policies, 1, 1, 1, s -> {}));
    }
  }

  @Test
  void jfrCountsCompletedV4AndLegacyCalls(@TempDir Path tmp) throws Exception {
    var file = tmp.resolve("test.jfr");
    try (var rec = new io.jvmdebate.telemetry.ResearchJfrRecorder(file)) {
      for (var status : List.of("COMPLETE", "SUCCESS", "TRUNCATED")) {
        var evt = new io.jvmdebate.telemetry.InferenceCallEvent();
        evt.begin();
        evt.status = status;
        evt.end();
        evt.commit();
      }
    }
    var m = new io.jvmdebate.telemetry.JfrMetricsExtractor().extract(file);
    assertEquals(3, m.inferenceCalls());
    assertEquals(2, m.successfulCalls());
  }

  Generation guided(String type, String text) {
    return Guided.decode(type, new Generation(Status.COMPLETE, text, 10, 2, 2, 40, "done"));
  }

  @Test
  void separateGuidedFormatPreservesStrictGrader() {
    assertEquals("FINAL: -6.5", guided("NUMERIC", "{ \"answer\": -6.5 }").answer());
    assertEquals("FINAL: B", guided("CHOICE", "{\"answer\":\"B\"}").answer());
    assertTrue(Evidence.key("B", "CHOICE").isBlank());
    assertTrue(Evidence.key("42", "NUMERIC").isBlank());
    assertTrue(Guided.schema("NUMERIC").has("required"));
  }

  @Test
  void guidedRejectsAmbiguousOrPartialReplies() {
    for (String text :
        List.of(
            "42",
            "{\"answer\":2,\"answer\":4}",
            "{\"answer\":1e500}",
            "{\"answer\":+1}",
            "{\"answer\":1} junk"))
      assertEquals(Status.PROTOCOL_ERROR, guided("NUMERIC", text).status());
    var incomplete = new Generation(Status.TRUNCATED, "{\"answer\":4}", 1, 2, 1, 12, "length");
    assertTrue(Guided.decode("NUMERIC", incomplete).completedAnswer().isEmpty());
    assertEquals(Status.PROTOCOL_ERROR, guided("CHOICE", "{\"answer\":\"AB\"}").status());
  }
}
