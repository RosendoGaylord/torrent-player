package us.shandian.giga.get;

import java.util.Objects;

/**
 * Adapted from NewPipe v0.29.3 DownloadRunnable.java, GPLv3.
 * Copyright NewPipe/Giga contributors; original source is in third_party.
 * The upstream long-lived block-acquisition loop is retained. CineTor delegates
 * HTTP verification and exact-length body reading to its transport adapter,
 * commits verified blocks through a mission, and bounds retry at track level.
 */
public final class CineTorDownloadRunnable extends Thread {
    private final CineTorDownloadMission mMission;

    public CineTorDownloadRunnable(CineTorDownloadMission mission, int id) {
        super("CineTor-NewPipe-" + id);
        mMission = Objects.requireNonNull(mission);
    }

    @Override
    public void run() {
        while (mMission.running() && !isInterrupted()) {
            CineTorDownloadMission.Block block = mMission.acquireBlock();
            if (block == null) break;
            try {
                byte[] data = mMission.fetch(block);
                mMission.complete(block, data);
            } catch (Throwable failure) {
                // Report to the single coordinator; it drains all workers before
                // any retry, and never retries an explicit HTTP refusal.
                mMission.fail(failure);
                break;
            }
        }
    }
}
