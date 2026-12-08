package com.retrogames

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativePlayerSessionCoordinatorTest {

    @After
    fun tearDown() {
        NativePlayerSessionCoordinator.clearForTests()
    }

    @Test
    fun onlyOneOwnerCanAcquireTheSameNativeCore() {
        val firstOwner = Any()
        val secondOwner = Any()

        assertTrue(NativePlayerSessionCoordinator.acquire("sameboy", firstOwner))
        assertFalse(NativePlayerSessionCoordinator.acquire("sameboy", secondOwner))
        assertTrue(NativePlayerSessionCoordinator.isInUse("sameboy"))
    }

    @Test
    fun releasingWithAnotherOwnerCannotCloseTheActiveSession() {
        val activeOwner = Any()
        val unrelatedOwner = Any()

        assertTrue(NativePlayerSessionCoordinator.acquire("mgba", activeOwner))
        NativePlayerSessionCoordinator.release("mgba", unrelatedOwner)

        assertTrue(NativePlayerSessionCoordinator.isInUse("mgba"))
        assertFalse(NativePlayerSessionCoordinator.acquire("mgba", unrelatedOwner))
    }

    @Test
    fun releasedCoreCanBeAcquiredByANewOwner() {
        val firstOwner = Any()
        val nextOwner = Any()

        assertTrue(NativePlayerSessionCoordinator.acquire("sameboy", firstOwner))
        NativePlayerSessionCoordinator.release("sameboy", firstOwner)

        assertFalse(NativePlayerSessionCoordinator.isInUse("sameboy"))
        assertTrue(NativePlayerSessionCoordinator.acquire("sameboy", nextOwner))
    }

    @Test
    fun differentCoresCanRunIndependently() {
        assertTrue(NativePlayerSessionCoordinator.acquire("sameboy", Any()))
        assertTrue(NativePlayerSessionCoordinator.acquire("mgba", Any()))
        assertTrue(NativePlayerSessionCoordinator.isInUse("sameboy"))
        assertTrue(NativePlayerSessionCoordinator.isInUse("mgba"))
    }
}
