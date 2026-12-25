package io.jvmdebate.agent;

import java.util.Optional;

/** The key represents candidate agreement, not a probability of truth. */
@FunctionalInterface
public interface AnswerValidator {
    Optional<String> key(String question, String candidate);

    /** Minimal structural validation for live free-text demo; not factual verification. */
    static AnswerValidator structural() {
        return (q, a) -> a == null || a.isBlank()
            ? Optional.empty()
            : Optional.of(a.strip().replaceAll("\\s+", " "));
    }
}
