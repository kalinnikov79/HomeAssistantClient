package ru.kalinnikov.homeassistantclient.widget

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TapLockTest {

    @Before
    fun clearLocks() {
        // Блокировки общие для процесса: сбрасываем их перед каждым тестом.
        for (widget in 1..3) for (key in 0..1) TapLock.release(widget, key)
    }

    @Test
    fun firstTapIsAllowedAndSecondWithinLockIsDenied() {
        assertTrue(TapLock.tryAcquire(1, 0, nowMs = 10_000))
        assertFalse(TapLock.tryAcquire(1, 0, nowMs = 10_000 + TapLock.LOCK_MS - 1))
    }

    @Test
    fun tapIsAllowedAgainAfterLockExpires() {
        assertTrue(TapLock.tryAcquire(1, 0, nowMs = 10_000))
        assertTrue(TapLock.tryAcquire(1, 0, nowMs = 10_000 + TapLock.LOCK_MS))
    }

    @Test
    fun deniedTapDoesNotExtendLock() {
        assertTrue(TapLock.tryAcquire(1, 0, nowMs = 10_000))
        assertFalse(TapLock.tryAcquire(1, 0, nowMs = 12_000))
        // Отказ в 12 с не продлевает блокировку: 15 с — уже можно.
        assertTrue(TapLock.tryAcquire(1, 0, nowMs = 15_000))
    }

    @Test
    fun locksAreSeparatePerKeyAndPerWidget() {
        assertTrue(TapLock.tryAcquire(1, 0, nowMs = 10_000))
        assertTrue(TapLock.tryAcquire(1, 1, nowMs = 10_000))
        assertTrue(TapLock.tryAcquire(2, 0, nowMs = 10_000))
    }

    @Test
    fun releaseLetsTapThroughImmediately() {
        assertTrue(TapLock.tryAcquire(1, 0, nowMs = 10_000))
        TapLock.release(1, 0)
        assertTrue(TapLock.tryAcquire(1, 0, nowMs = 10_001))
    }
}
