package io.jvmdebate.v4;

import io.jvmdebate.evaluation.AnswerNormalizer;
import java.math.BigDecimal;
import java.util.*;

/** No code execution. Only whole, explicit arithmetic expressions with finite decimal results. */
final class Evidence {
  private final String s;
  private int pos;

  private Evidence(String s) {
    this.s = s;
  }

  static Optional<String> arithmetic(String text) {
    if (text == null || text.length() > 160) return Optional.empty();
    String t =
        text.trim()
            .replaceFirst("(?i)^(?:what is|calculate|compute|evaluate)\\s+", "")
            .replaceFirst("[?=]$", "")
            .strip()
            .replace('×', '*')
            .replace('÷', '/')
            .replace('−', '-');
    if (!t.matches("[0-9 .()+*/-]+") || !t.matches(".*[+*/-].*")) return Optional.empty();
    try {
      var parser = new Evidence(t);
      var val = parser.sum().stripTrailingZeros();
      if (!parser.end() || Math.abs(val.scale()) > 160 || val.precision() > 160)
        return Optional.empty();
      return Optional.of(val.toPlainString());
    } catch (RuntimeException ex) {
      return Optional.empty();
    }
  }

  private boolean end() {
    while (pos < s.length() && s.charAt(pos) == ' ') pos++;
    return pos >= s.length();
  }

  private boolean take(char c) {
    if (!end() && s.charAt(pos) == c) {
      pos++;
      return true;
    }
    return false;
  }

  private BigDecimal sum() {
    BigDecimal n = product();
    for (; ; ) {
      if (take('+')) n = n.add(product());
      else if (take('-')) n = n.subtract(product());
      else return n;
    }
  }

  private BigDecimal product() {
    BigDecimal n = atom();
    for (; ; ) {
      if (take('*')) n = n.multiply(atom());
      else if (take('/')) n = n.divide(atom());
      else return n;
    }
  }

  private BigDecimal atom() {
    if (take('-')) return atom().negate();
    if (take('+')) return atom();
    if (take('(')) {
      var v = sum();
      if (!take(')')) throw new IllegalArgumentException();
      return v;
    }
    int start = pos;
    while (pos < s.length() && "0123456789.".indexOf(s.charAt(pos)) >= 0) pos++;
    return new BigDecimal(s.substring(start, pos));
  }

  static String key(String answer, String type) {
    if (answer == null || answer.isBlank()) return "";
    if (type.equals("CLAIM")) return Set.of("TRUE","FALSE").contains(answer.strip()) ? answer.strip() : "";
    if (type.equals("TEXT")) return answer.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    return AnswerNormalizer.extract(answer, type).orElse("");
  }

  static String classify(String a, String b, String evidence) {
    if (a.isEmpty() || b.isEmpty()) return "INCOMPLETE";
    if (!a.equals(b)) return "DISAGREEMENT";
    if (evidence.isEmpty()) return "UNVERIFIED_AGREEMENT";
    return a.equals(evidence) ? "SUPPORTED_AGREEMENT" : "FALSE_CONSENSUS";
  }
}
