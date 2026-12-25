package io.jvmdebate.v4;

import com.google.gson.Gson;
import java.nio.file.*;
import java.util.*;

/**
 * Estimate the marginal timely-correctness gain using only information available after proposal.
 */
record Router(
    int version,
    List<String> trainIds,
    List<String> trainPrompts,
    String model,
    String verifier,
    double[] weights) {
  static Router load(Path file) throws Exception {
    var r = new Gson().fromJson(Files.readString(file), Router.class);
    if (r.version != 1
        || r.trainIds.isEmpty()
        || r.trainPrompts.isEmpty()
        || r.weights.length != 6
        || Arrays.stream(r.weights).anyMatch(w -> !Double.isFinite(w)))
      throw new IllegalArgumentException("Bad router");
    return r;
  }

  static double[] features(
      String question, String type, String candidate, long elapsedMs, long budget) {
    return new double[] {
      1,
      type.equals("CHOICE") ? 1 : 0,
      Math.min(1, question.length() / 500.0),
      Math.min(1, candidate.length() / 350.0),
      Evidence.key(candidate, type).isBlank() ? 1 : 0,
      Math.min(1, (double) elapsedMs / budget)
    };
  }

  double gain(double[] x) {
    double y = 0;
    for (int i = 0; i < weights.length; i++) y += x[i] * weights[i];
    return Math.clamp(y, -1, 1);
  }

  void check(String primary, String second) {
    if (!model.equals(primary) || !verifier.equals(second))
      throw new IllegalArgumentException("Router model mismatch");
  }
}
