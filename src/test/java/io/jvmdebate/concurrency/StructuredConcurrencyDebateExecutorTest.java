package io.jvmdebate.concurrency;

import io.jvmdebate.agent.*;
import io.jvmdebate.agent.DebateAgents.*;
import io.jvmdebate.concurrency.StructuredConcurrencyDebateExecutor.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class StructuredConcurrencyDebateExecutorTest {
    private abstract static class Base implements DebateAgents {
        @Override public String propose(String q, Deadline d) { return "original"; }
        @Override public String synthesize(String q, String p, List<Critique> c, Deadline d) throws Exception {
            return "synthesized";
        }
    }
    private StructuredConcurrencyDebateExecutor executor(DebateAgents a, ThreadMode mode, Policy policy) {
        return new StructuredConcurrencyDebateExecutor(a, AnswerValidator.structural(),
                new Config(mode, policy, 2, Duration.ofMillis(200)));
    }

    @Test void firstValidCancelsSlowCritics() throws Exception {
        CountDownLatch all = new CountDownLatch(3);
        AtomicInteger interrupted = new AtomicInteger();
        var a = new Base() {
            @Override public Critique critique(Specialty s, String q, String p, Deadline d) throws Exception {
                assertTrue(Thread.currentThread().isVirtual());
                // The winning task may cancel a sibling while it is still returning
                // from the barrier. Count interruption over the entire waiting region.
                try {
                    all.countDown();
                    if (!all.await(2, TimeUnit.SECONDS)) throw new IllegalStateException("Not concurrent");
                    if (s == Specialty.FACTUAL) return new Critique(s, "candidate", "reason");
                    Thread.sleep(8000);
                    throw new AssertionError("Slow critic should be interrupted");
                } catch (InterruptedException ex) {
                    if (s != Specialty.FACTUAL) interrupted.incrementAndGet();
                    throw ex;
                }
            }
        };
        var r = executor(a, ThreadMode.VIRTUAL, Policy.FIRST_VALID).execute("question", Duration.ofSeconds(4));
        assertEquals("synthesized", r.answer());
        assertEquals(Stop.SYNTHESIZED, r.reason());
        assertEquals(2, interrupted.get());
        assertTrue(r.deadlineMet());
    }

    @Test void invalidAndFailedCriticsDoNotWin() throws Exception {
        var a = new Base() {
            @Override public Critique critique(Specialty s, String q, String p, Deadline d) throws Exception {
                return switch (s) {
                    case FACTUAL -> new Critique(s, "", "reason");
                    case LOGICAL -> throw new IllegalStateException("failed critic");
                    case RELEVANCE -> new Critique(s, "valid", "reason");
                };
            }
        };
        var r = executor(a, ThreadMode.PLATFORM, Policy.FIRST_VALID).execute("q", Duration.ofSeconds(3));
        assertEquals(Stop.SYNTHESIZED, r.reason());
        assertEquals(1, r.criticsAccepted());
    }

    @Test void consensusRequiresTwoMatchingCandidates() throws Exception {
        var a = new Base() {
            @Override public Critique critique(Specialty s, String q, String p, Deadline d) {
                return new Critique(s, s.name(), "reason");
            }
        };
        var r = executor(a, ThreadMode.VIRTUAL, Policy.CONSENSUS).execute("q", Duration.ofSeconds(3));
        assertEquals(Stop.NO_QUORUM, r.reason());
        assertEquals("original", r.answer());
        assertFalse(r.quorum());
    }

    @Test void matchingConsensusWorks() throws Exception {
        var a = new Base() {
            @Override public Critique critique(Specialty s, String q, String p, Deadline d) {
                return new Critique(s, "same candidate", "reason");
            }
        };
        var r = executor(a, ThreadMode.VIRTUAL, Policy.CONSENSUS).execute("q", Duration.ofSeconds(3));
        assertTrue(r.quorum()); assertEquals(Stop.SYNTHESIZED, r.reason());
    }

    @Test void criticDeadlineRetainsProposer() throws Exception {
        var a = new Base() {
            @Override public Critique critique(Specialty s, String q, String p, Deadline d) throws Exception {
                Thread.sleep(8000);
                return new Critique(s, "never", "reason");
            }
        };
        var r = executor(a, ThreadMode.VIRTUAL, Policy.CONSENSUS).execute("q", Duration.ofMillis(700));
        assertEquals(Stop.CRITIC_DEADLINE, r.reason());
        assertEquals("original", r.answer());
        assertTrue(r.elapsedMs() < 3000);
    }

    @Test void synthesisFailureRetainsProposer() throws Exception {
        var a = new Base() {
            @Override public Critique critique(Specialty s, String q, String p, Deadline d) {
                return new Critique(s, "candidate", "reason");
            }
            @Override public String synthesize(String q, String p, List<Critique> c, Deadline d) throws Exception {
                throw new java.io.IOException("stream aborted");
            }
        };
        var r = executor(a, ThreadMode.VIRTUAL, Policy.FIRST_VALID).execute("q", Duration.ofSeconds(3));
        assertEquals(Stop.SYNTHESIS_FAILED, r.reason()); assertEquals("original", r.answer());
    }
}
