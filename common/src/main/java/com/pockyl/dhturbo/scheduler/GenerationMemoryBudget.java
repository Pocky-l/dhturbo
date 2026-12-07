package com.pockyl.dhturbo.scheduler;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Tracks explicit memory weight across adaptive worldgen caches and enforces eviction limits.
 */
public final class GenerationMemoryBudget {
    private final long maxBytes;
    private final AtomicLong usedBytes = new AtomicLong();

    public GenerationMemoryBudget(long maxMegabytes) {
        this.maxBytes = Math.max(32L, maxMegabytes) * 1024L * 1024L;
    }

    public boolean tryAllocate(long bytes) {
        while (true) {
            long cur = usedBytes.get();
            if (cur + bytes > maxBytes) {
                return false;
            }
            if (usedBytes.compareAndSet(cur, cur + bytes)) {
                return true;
            }
        }
    }

    public void release(long bytes) {
        usedBytes.addAndGet(-Math.max(0L, bytes));
    }

    public long usedBytes() { return usedBytes.get(); }
    public long maxBytes() { return maxBytes; }
}
