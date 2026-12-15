package us.shandian.giga.get;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Adapted from TeamNewPipe/NewPipe v0.29.3, DownloadMission.java (GPLv3).
 * Original NewPipe/Giga contributors retain copyright.
 * Upstream: 8e15d04efea1285839c9e1f9fcd0792d8476770b.
 *
 * CineTor changes: single track per mission, validated transfer adapter,
 * bounded block count and a contiguous durable checkpoint owned by CineTor.
 * No Java object serialization, network authorization or Android service state.
 */
public final class CineTorDownloadMission {
    public interface Transfer {
        boolean active();
        byte[] fetch(long first, long last) throws Exception;
        void write(long offset, byte[] data) throws Exception;
        void progress(long contiguousBytes) throws Exception;
    }

    static final class Block {
        int position;
        int done;
        int last;
    }

    private final Object LOCK = new Object();
    private final long length;
    private final int blockSize;
    private final int[] blocks;
    private final boolean[] blockAcquired;
    private final Transfer transfer;
    private final List<Throwable> failures = new ArrayList<>();
    private boolean stopped;
    private int nextCandidate;
    private int span = 1;

    /** Coalesce only adjacent unclaimed blocks. Checkpoint units never change. */
    public void setRequestBlocks(int count) {
        if (count < 1 || count > 4) throw new IllegalArgumentException();
        synchronized (LOCK) { span = count; }
    }
    private int firstIncomplete;
    private long contiguous;
    private long downloaded;

    public CineTorDownloadMission(long length, int blockSize, long prefix, Transfer transfer) {
        this(length, blockSize, prefix, new int[0], transfer);
    }

    public CineTorDownloadMission(long length, int blockSize, long prefix, int[] completed, Transfer transfer) {
        if (length <= 0 || blockSize != 512 * 1024 || prefix < 0 || prefix > length
                || (length - 1) / blockSize >= 65536)
            throw new IllegalArgumentException("Invalid block mission");
        this.length = length;
        this.blockSize = blockSize;
        this.transfer = java.util.Objects.requireNonNull(transfer);
        int count = (int) ((length - 1) / blockSize + 1);
        this.blocks = new int[count];
        this.blockAcquired = new boolean[count];
        this.contiguous = prefix;
        this.downloaded = prefix;
        for (int i = 0; i < count; i++) {
            long start = (long) i * blockSize;
            long size = Math.min(blockSize, length - start);
            blocks[i] = prefix >= start + size ? -1 : (int) Math.max(0L, prefix - start);
        }
        int previous = -1;
        for (int index : completed) {
            long start = (long) index * blockSize;
            if (index <= previous || index < 0 || index >= count || start <= prefix)
                throw new IllegalArgumentException("Invalid saved block");
            blocks[index] = -1;
            downloaded += Math.min(blockSize, length - start);
            previous = index;
        }
        while (firstIncomplete < count && blocks[firstIncomplete] < 0) firstIncomplete++;
        nextCandidate = firstIncomplete;
    }

    // Port of upstream acquireBlock/releaseBlock; scan cursor avoids rescanning
    // completed blocks. A failed block ends this attempt; the outer engine retries.
    Block acquireBlock() {
        synchronized (LOCK) {
            if (stopped || !transfer.active()) return null;
            for (int i = nextCandidate; i < blockAcquired.length; i++) {
                if (!blockAcquired[i] && blocks[i] >= 0) {
                    Block block = new Block();
                    block.position = i;
                    block.done = blocks[i];
                    blockAcquired[i] = true;
                    block.last = i;
                    while (block.last + 1 < blocks.length && block.last - i + 1 < span
                            && blocks[block.last + 1] == 0 && !blockAcquired[block.last + 1]) {
                        blockAcquired[++block.last] = true;
                    }
                    nextCandidate = block.last + 1;
                    return block;
                }
            }
        }
        return null;
    }

    void releaseBlock(int position, int done) {
        synchronized (LOCK) {
            blockAcquired[position] = false;
            blocks[position] = done;
        }
    }

    long start(Block block) {
        return (long) block.position * blockSize + block.done;
    }

    long end(Block block) {
        return Math.min(length - 1, ((long) block.last + 1) * blockSize - 1);
    }

    byte[] fetch(Block block) throws Exception {
        return transfer.fetch(start(block), end(block));
    }

    boolean running() {
        synchronized (LOCK) {
            return !stopped && transfer.active();
        }
    }

    void complete(Block block, byte[] data) throws Exception {
        synchronized (LOCK) {
            if (stopped || !transfer.active()) return;
            if (!blockAcquired[block.position] || blocks[block.position] != block.done
                    || data.length != end(block) - start(block) + 1)
                throw new IOException("Invalid verified block");
            transfer.write(start(block), data);
            downloaded += data.length;
            for (int i = block.position; i <= block.last; i++) releaseBlock(i, -1);
            while (firstIncomplete < blocks.length && blocks[firstIncomplete] < 0) {
                firstIncomplete++;
            }
            contiguous = firstIncomplete == blocks.length ? length :
                    (long) firstIncomplete * blockSize + Math.max(0, blocks[firstIncomplete]);
            transfer.progress(contiguous);
        }
    }

    void fail(Throwable failure) {
        synchronized (LOCK) {
            failures.add(failure);
            stopped = true;
        }
    }

    public void stop() {
        synchronized (LOCK) { stopped = true; }
    }

    public long contiguousBytes() {
        synchronized (LOCK) { return contiguous; }
    }

    public long downloadedBytes() {
        synchronized (LOCK) { return downloaded; }
    }

    public int[] completedBlocks() {
        synchronized (LOCK) {
            int count = 0;
            for (int i = firstIncomplete + 1; i < blocks.length; i++) if (blocks[i] < 0) count++;
            int[] result = new int[count];
            int j = 0;
            for (int i = firstIncomplete + 1; i < blocks.length; i++) if (blocks[i] < 0) result[j++] = i;
            return result;
        }
    }

    public List<Throwable> failures() {
        synchronized (LOCK) { return new ArrayList<>(failures); }
    }
}
