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
     * inside the window (including this one).
     */
    public int record(String normalizedAddress, Instant now) {
        Deque<Instant> timestamps = attempts.computeIfAbsent(normalizedAddress, key -> new ArrayDeque<>());
        Instant cutoff = now.minusSeconds(windowSeconds);
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(cutoff)) {
                timestamps.pollFirst();
            }
            timestamps.addLast(now);
            return timestamps.size();
        }
    }
}
