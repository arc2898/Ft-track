package com.arc2898.selftrack

import org.junit.Assert.assertTrue

/**
 * Polls [condition] every 25ms until it holds or [timeoutMs] elapses, then
 * fails the test with the last evaluation.
 *
 * The engine and the service move between their own dispatcher threads, so
 * tests must wait for a state transition instead of sleeping a fixed amount.
 */
internal fun awaitTrue(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
        if (condition()) return
        Thread.sleep(25L)
    }
    assertTrue("Condition not met within ${timeoutMs}ms", condition())
}
