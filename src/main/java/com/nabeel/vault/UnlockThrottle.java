package com.nabeel.vault;

import java.util.function.LongSupplier;

/** Slows down guessing: after five wrong passwords, each further miss doubles the wait. */
final class UnlockThrottle {

    private static final int FREE_ATTEMPTS = 5;
    private static final long FIRST_WAIT_MS = 30_000;
    private static final long MAX_WAIT_MS = 15 * 60_000;

    private final LongSupplier clock;
    private int failures;
    private long blockedUntil;

    UnlockThrottle(LongSupplier clock) {
        this.clock = clock;
    }

    long secondsLeft() {
        return Math.max(0, (blockedUntil - clock.getAsLong() + 999) / 1000);
    }

    void failed() {
        failures++;
        if (failures >= FREE_ATTEMPTS) {
            int doublings = Math.min(failures - FREE_ATTEMPTS, 10);
            blockedUntil = clock.getAsLong() + Math.min(MAX_WAIT_MS, FIRST_WAIT_MS << doublings);
        }
    }

    void succeeded() {
        failures = 0;
        blockedUntil = 0;
    }
}
