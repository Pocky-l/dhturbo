package com.pockyl.dhturbo.scheduler;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Coordinates single-flight deduplication and cancellation for concurrent LOD tile requests.
 */
public final class WorldgenWorkCoordinator {
    private final ConcurrentHashMap<Long, CompletableFuture<?>> inFlight = new ConcurrentHashMap<>();

    @SuppressWarnings("unchecked")
    public <T> CompletableFuture<T> singleFlight(long key, Supplier<CompletableFuture<T>> taskSupplier) {
        CompletableFuture<T> existing = (CompletableFuture<T>) inFlight.get(key);
        if (existing != null && !existing.isCompletedExceptionally()) {
            return existing;
        }
        CompletableFuture<T> created = taskSupplier.get();
        CompletableFuture<T> prev = (CompletableFuture<T>) inFlight.putIfAbsent(key, created);
        if (prev != null && !prev.isCompletedExceptionally()) {
            return prev;
        }
        created.whenComplete((res, err) -> inFlight.remove(key, created));
        return created;
    }

    public void cancelObsolete(long key) {
        CompletableFuture<?> f = inFlight.remove(key);
        if (f != null) {
            f.cancel(false);
        }
    }

    public int inFlightCount() {
        return inFlight.size();
    }
}
