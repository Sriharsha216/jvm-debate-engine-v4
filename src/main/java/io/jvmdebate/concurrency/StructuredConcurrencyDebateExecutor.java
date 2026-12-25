package io.jvmdebate.concurrency;

import io.jvmdebate.agent.AnswerValidator;
import io.jvmdebate.agent.DebateAgents;
import io.jvmdebate.agent.DebateAgents.Critique;
import io.jvmdebate.agent.DebateAgents.Specialty;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.StructuredTaskScope;
import java.util.concurrent.StructuredTaskScope.Joiner;
import java.util.concurrent.StructuredTaskScope.Subtask;
import java.util.concurrent.ThreadFactory;

/** One independently scoped debate. An accepted proposer is never overwritten by partial output. */
public final class StructuredConcurrencyDebateExecutor {
    public enum ThreadMode { VIRTUAL, PLATFORM }
    public enum Policy { FIRST_VALID, CONSENSUS }
    public enum Stop { SYNTHESIZED, PROPOSER_ONLY, PROPOSER_FAILED, PROPOSER_INVALID,
        CRITIC_DEADLINE, NO_QUORUM, SYNTHESIS_FAILED, SYNTHESIS_INVALID, DEADLINE }
    public record Result(String answer, Stop reason, boolean deadlineMet, long elapsedMs,
                         int criticsAccepted, boolean quorum, String validationDescription) {}
    public record Config(ThreadMode mode, Policy policy, int quorum, Duration synthesisReserve) {
        public Config {
            Objects.requireNonNull(mode); Objects.requireNonNull(policy);
            Objects.requireNonNull(synthesisReserve);
            if (quorum < 2 || quorum > Specialty.values().length || synthesisReserve.isNegative()
                    || synthesisReserve.compareTo(Duration.ofDays(1)) > 0)
                throw new IllegalArgumentException("Invalid configuration");
        }
    }

    private final DebateAgents agents;
    private final AnswerValidator validator;
    private final Config config;
    private final ThreadFactory factory;

    public StructuredConcurrencyDebateExecutor(DebateAgents agents, AnswerValidator validator, Config config) {
        this.agents = Objects.requireNonNull(agents);
        this.validator = Objects.requireNonNull(validator);
        this.config = Objects.requireNonNull(config);
        factory = config.mode() == ThreadMode.VIRTUAL
                ? Thread.ofVirtual().name("v4-critic-", 0).factory()
                : Thread.ofPlatform().name("v4-critic-", 0).factory();
    }

    public Result execute(String question, Duration budget) throws InterruptedException {
        if (question == null || question.isBlank()) throw new IllegalArgumentException("Empty question");
        long start = System.nanoTime();
        Deadline deadline = Deadline.after(budget);
        String proposer;
        try {
            if (deadline.expired()) return finish("", Stop.DEADLINE, start, deadline, List.of(), false);
            proposer = agents.propose(question, deadline);
        } catch (InterruptedException ex) { throw ex; }
          catch (Exception ex) { return finish("", Stop.PROPOSER_FAILED, start, deadline, List.of(), false); }

        if (deadline.expired()) return finish("", Stop.DEADLINE, start, deadline, List.of(), false);
        if (validator.key(question, proposer).isEmpty())
            return finish("", Stop.PROPOSER_INVALID, start, deadline, List.of(), false);

        Deadline criticDeadline = deadline.reserve(config.synthesisReserve());
        if (criticDeadline.expired())
            return finish(proposer, Stop.PROPOSER_ONLY, start, deadline, List.of(), false);
        VoteJoiner joiner = new VoteJoiner(question, criticDeadline);
        boolean timedOut = false;
        Duration criticBudget = criticDeadline.remaining();
        if (criticBudget.isZero()) return finish(proposer, Stop.PROPOSER_ONLY, start, deadline, List.of(), false);
        try (var scope = StructuredTaskScope.open(joiner,
                c -> c.withThreadFactory(factory).withName("v4-critics").withTimeout(criticBudget))) {
            for (Specialty specialty : Specialty.values()) {
                if (scope.isCancelled()) break;
                scope.fork(() -> {
                    Critique critique = agents.critique(specialty, question, proposer, criticDeadline);
                    if (critique == null || critique.specialty() != specialty)
                        throw new IllegalArgumentException("Invalid critic identity");
                    return critique;
                });
            }
            try { scope.join(); }
            catch (StructuredTaskScope.TimeoutException ex) { timedOut = true; }
        }
        var accepted = joiner.snapshot();
        boolean quorum = joiner.reached();
        if (!quorum)
            return finish(proposer, timedOut ? Stop.CRITIC_DEADLINE : Stop.NO_QUORUM, start, deadline, accepted, false);
        if (deadline.expired()) return finish(proposer, Stop.DEADLINE, start, deadline, accepted, true);

        try {
            String synthesized = agents.synthesize(question, proposer, accepted, deadline);
            if (deadline.expired()) return finish(proposer, Stop.DEADLINE, start, deadline, accepted, true);
            if (validator.key(question, synthesized).isEmpty())
                return finish(proposer, Stop.SYNTHESIS_INVALID, start, deadline, accepted, true);
            return finish(synthesized, Stop.SYNTHESIZED, start, deadline, accepted, true);
        } catch (InterruptedException ex) { throw ex; }
          catch (Exception ex) { return finish(proposer, Stop.SYNTHESIS_FAILED, start, deadline, accepted, true); }
    }

    private Result finish(String answer, Stop reason, long start, Deadline deadline,
                          List<Critique> accepted, boolean quorum) {
        return new Result(answer, reason, !deadline.expired(), Duration.ofNanos(System.nanoTime()-start).toMillis(),
                accepted.size(), quorum, "CALLER_VALIDATOR; not a factual guarantee");
    }

    private final class VoteJoiner implements Joiner<Critique, List<Critique>> {
        private final String question;
        private final Deadline deadline;
        private final List<Critique> accepted = new ArrayList<>();
        private final Map<String, Integer> votes = new HashMap<>();
        private boolean reached;
        VoteJoiner(String question, Deadline deadline) { this.question = question; this.deadline = deadline; }

        @Override public synchronized boolean onComplete(Subtask<? extends Critique> task) {
            if (reached || deadline.expired()) return true;
            if (task.state() != Subtask.State.SUCCESS) return false;
            Critique critique = task.get();
            if (critique.rationale() == null || critique.rationale().isBlank()) return false;
            Optional<String> key = validator.key(question, critique.candidate());
            if (key.isEmpty()) return false;
            accepted.add(critique);
            int count = votes.merge(key.get(), 1, Integer::sum);
            reached = config.policy() == Policy.FIRST_VALID || count >= config.quorum();
            return reached; // Java 25 cancels the remaining subtasks on true.
        }
        @Override public List<Critique> result() { return snapshot(); }
        synchronized List<Critique> snapshot() { return List.copyOf(accepted); }
        synchronized boolean reached() { return reached; }
    }
}
