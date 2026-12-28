package com.nabeel.vault;

import static org.junit.Assert.assertEquals;

import java.util.concurrent.atomic.AtomicLong;

import org.junit.Test;

public class UnlockThrottleTest {
    @Test
    public void waitsDoubleAfterFiveMissesAndResetOnSuccess() {
        AtomicLong now = new AtomicLong(1_000_000);
        UnlockThrottle throttle = new UnlockThrottle(now::get);
        for (int i = 0; i < 4; i++) {
            throttle.failed();
        }
        assertEquals(0, throttle.secondsLeft());
        throttle.failed();
        assertEquals(30, throttle.secondsLeft());
        now.addAndGet(30_000);
        assertEquals(0, throttle.secondsLeft());
        throttle.failed();
        assertEquals(60, throttle.secondsLeft());
        for (int i = 0; i < 40; i++) {
            throttle.failed();
        }
        assertEquals(15 * 60, throttle.secondsLeft());
        throttle.succeeded();
        assertEquals(0, throttle.secondsLeft());
    }
}
