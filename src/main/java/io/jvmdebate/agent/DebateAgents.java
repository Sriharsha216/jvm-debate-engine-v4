package io.jvmdebate.agent;

import io.jvmdebate.concurrency.Deadline;
import java.util.List;

public interface DebateAgents {
    enum Specialty { FACTUAL, LOGICAL, RELEVANCE }
    record Critique(Specialty specialty, String candidate, String rationale) {}

    // Implementations must cooperate with interruption and respect the passed deadline.
    String propose(String question, Deadline deadline) throws Exception;
    Critique critique(Specialty specialty, String question, String proposer, Deadline deadline) throws Exception;
    String synthesize(String question, String proposer, List<Critique> critiques, Deadline deadline) throws Exception;
}
