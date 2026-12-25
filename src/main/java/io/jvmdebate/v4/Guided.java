package io.jvmdebate.v4;

import com.google.gson.*;
import io.jvmdebate.client.StreamingOllamaClient.*;
import java.util.regex.Pattern;

/** A separate, opt-in treatment. Do not relax the V3 grader for free-form baselines. */
final class Guided {
  private Guided() {}

  static boolean active(Engine.Query q) {
    return q.policy() == Engine.Policy.GUIDED && (q.type().equals("NUMERIC") || q.type().equals("CHOICE"));
  }

  static JsonObject schema(String type) {
    var spec = new JsonObject();
    if (type.equals("CHOICE")) {
      spec.addProperty("type", "string");
      var options = new JsonArray();
      for (char c = 'A'; c <= 'Z'; c++) options.add(String.valueOf(c));
      spec.add("enum", options);
    } else spec.addProperty("type", "number");
    var fields = new JsonObject();
    fields.add("answer", spec);
    var obj = new JsonObject();
    obj.addProperty("type", "object");
    obj.add("properties", fields);
    var required = new JsonArray();
    required.add("answer");
    obj.add("required", required);
    obj.addProperty("additionalProperties", false);
    return obj;
  }

  // Strict, bounded subset. Reject duplicate keys, exponents, extra text and incomplete objects.
  private static Pattern object(String literal) {
    return Pattern.compile("\\s*\\{\\s*\"answer\"\\s*:\\s*" + literal + "\\s*}\\s*");
  }

  private static final Pattern NUMBER = object("(-?(?:0|[1-9][0-9]{0,79})(?:\\.[0-9]{1,80})?)");
  private static final Pattern LETTER = object("\"([A-Z])\"");

  static Generation decode(String type, Generation wire) {
    if (wire.status() != Status.COMPLETE) return wire;
    var m = (type.equals("NUMERIC") ? NUMBER : LETTER).matcher(wire.answer());
    boolean valid = wire.answer().length() <= 512 && m.matches();
    String detail =
        "JSON response: " + wire.answer().substring(0, Math.min(wire.answer().length(), 512));
    return new Generation(
        valid ? Status.COMPLETE : Status.PROTOCOL_ERROR,
        valid ? "FINAL: " + m.group(1) : "",
        wire.inputTokens(),
        wire.outputTokens(),
        wire.nonEmptyFrames(),
        wire.latencyMs(),
        detail);
  }
}
