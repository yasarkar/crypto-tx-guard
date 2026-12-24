package com.esof401.txguard.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sliding-window attempt counter per sender address.
 * The evaluated request is added to the window; old timestamps are pruned on every call.
 * Sender entries with no attempts left inside the window are removed so the map does not grow forever.
 */
@Component
public class VelocityTracker {

    private final long windowSeconds;
    private final Map<String, Deque<Instant>> attempts = new ConcurrentHashMap<>();

    public VelocityTracker(@Value("${txguard.velocity.window-seconds:60}") long windowSeconds) {
        this.windowSeconds = windowSeconds;
    }

    /**
     * Records one attempt at the given time and returns the number of attempts
     * inside the window (including this one). Expired sender entries are evicted.
     */
    public int record(String normalizedAddress, Instant now) {
        Instant cutoff = now.minusSeconds(windowSeconds);
        int[] windowSize = new int[1];
        attempts.compute(normalizedAddress, (address, timestamps) -> {
            Deque<Instant> window = timestamps != null ? timestamps : new ArrayDeque<>();
            prune(window, cutoff);
            window.addLast(now);
            windowSize[0] = window.size();
            return window;
        });
        evictExpired(cutoff, normalizedAddress);
        return windowSize[0];
    }

    /** Number of sender addresses currently kept in memory (used by tests). */
    int trackedSenderCount() {
        return attempts.size();
    }

    private void evictExpired(Instant cutoff, String keepAddress) {
        for (String address : attempts.keySet()) {
            if (address.equals(keepAddress)) {
                continue;
            }
            attempts.computeIfPresent(address, (key, timestamps) -> {
                prune(timestamps, cutoff);
                return timestamps.isEmpty() ? null : timestamps;
            });
        }
    }

    private static void prune(Deque<Instant> timestamps, Instant cutoff) {
        while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(cutoff)) {
            timestamps.pollFirst();
        }
    }
}
