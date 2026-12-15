package us.shandian.giga.get;

import org.junit.Test;
import java.io.IOException;
import java.util.Arrays;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

/** Fixtures for the adapted NewPipe block mission. No real media or network required. */
public class CineTorDownloadMissionTest {
    private static final int B = 512 * 1024;
    private final byte[] source = new byte[7 * B + 29];

    public CineTorDownloadMissionTest() { new Random(42).nextBytes(source); }

    private final class Fixture implements CineTorDownloadMission.Transfer {
        final byte[] target = new byte[source.length];
        final AtomicBoolean active = new AtomicBoolean(true);
        final AtomicInteger inFlight = new AtomicInteger(), peak = new AtomicInteger();
        final Set<Long> seen = ConcurrentHashMap.newKeySet();
        CountDownLatch gate;
        final CountDownLatch paused = new CountDownLatch(1);
        long failAt = -1, shortAt = -1, pauseAfter = -1, slowAt = -1, previous = 0;

        public boolean active() { return active.get(); }
        public byte[] fetch(long first, long last) throws Exception {
            if (!seen.add(first)) throw new AssertionError("Duplicate block");
            int n = inFlight.incrementAndGet();
            peak.accumulateAndGet(n, Math::max);
            try {
                if (gate != null && first < 3L * B) {
                    gate.countDown();
                    if (!gate.await(5, TimeUnit.SECONDS)) throw new IOException("Concurrency gate");
                }
                // A pause fixture needs at least one outstanding gap when block zero commits.
                if (pauseAfter == B && first >= B && !paused.await(5, TimeUnit.SECONDS))
                    throw new IOException("Pause gate timeout");
                if (first == slowAt) Thread.sleep(80);
                if (first == failAt) throw new IOException("Fixture failure");
                return Arrays.copyOfRange(source, (int) first, (int) last + 1 - (first == shortAt ? 1 : 0));
            } finally { inFlight.decrementAndGet(); }
        }
        public void write(long offset, byte[] data) {
            System.arraycopy(data, 0, target, (int) offset, data.length);
        }
        public void progress(long bytes) {
            if (bytes < previous) throw new AssertionError("Regressive contiguous prefix");
            previous = bytes;
            if (pauseAfter >= 0 && bytes >= pauseAfter) {
                active.set(false);
                paused.countDown();
            }
        }
        boolean exact(long bytes) {
            return Arrays.equals(Arrays.copyOf(source, (int) bytes), Arrays.copyOf(target, (int) bytes));
        }
    }

    private CineTorDownloadMission run(Fixture fixture, long prefix) throws Exception {
        CineTorDownloadMission m = new CineTorDownloadMission(source.length, B, prefix, fixture);
        Thread[] workers = { new CineTorDownloadRunnable(m, 1), new CineTorDownloadRunnable(m, 2),
                new CineTorDownloadRunnable(m, 3) };
        try {
            for (Thread t : workers) t.start();
            for (Thread t : workers) {
                t.join(5000);
                assertFalse("Worker timeout", t.isAlive());
            }
            return m;
        } finally {
            m.stop();
            for (Thread t : workers) {
                t.interrupt();
                t.join(5000);
            }
        }
    }

    @Test public void concurrentExactBytesAndNoDuplicates() throws Exception {
        Fixture f = new Fixture();
        f.gate = new CountDownLatch(3);
        f.slowAt = 0;
        CineTorDownloadMission m = run(f, 0);
        assertTrue(m.failures().isEmpty());
        assertEquals(3, f.peak.get());
        assertEquals(8, f.seen.size());
        assertEquals(source.length, m.contiguousBytes());
        assertTrue(f.exact(source.length));
    }

    @Test public void failedOrShortBlockCannotAdvancePrefix() throws Exception {
        Fixture f = new Fixture();
        f.gate = new CountDownLatch(3);
        f.failAt = 0;
        CineTorDownloadMission m = run(f, 0);
        assertFalse(m.failures().isEmpty());
        assertEquals(0, m.contiguousBytes());
        f = new Fixture();
        f.shortAt = 0;
        m = run(f, 0);
        assertFalse(m.failures().isEmpty());
        assertEquals(0, m.contiguousBytes());
    }

    @Test public void pauseAndResumeVerifiedPrefix() throws Exception {
        Fixture f = new Fixture();
        f.pauseAfter = B;
        CineTorDownloadMission m = run(f, 0);
        long prefix = m.contiguousBytes();
        assertTrue(prefix >= B && prefix < source.length && f.exact(prefix));
        Fixture resumed = new Fixture();
        System.arraycopy(f.target, 0, resumed.target, 0, (int) prefix);
        m = run(resumed, prefix);
        assertTrue(m.failures().isEmpty());
        assertEquals(source.length, m.contiguousBytes());
        assertTrue(resumed.exact(source.length));
    }

    @Test public void partialBlockAndInactiveMission() throws Exception {
        Fixture f = new Fixture();
        int prefix = B + 137;
        System.arraycopy(source, 0, f.target, 0, prefix);
        CineTorDownloadMission m = run(f, prefix);
        assertTrue(f.seen.contains((long) prefix));
        assertEquals(source.length, m.contiguousBytes());
        assertTrue(f.exact(source.length));
        f = new Fixture();
        f.active.set(false);
        m = run(f, 0);
        assertTrue(f.seen.isEmpty());
        assertEquals(0, m.contiguousBytes());
    }
}
