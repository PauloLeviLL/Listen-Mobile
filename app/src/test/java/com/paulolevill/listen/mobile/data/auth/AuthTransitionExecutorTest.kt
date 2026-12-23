package com.paulolevill.listen.mobile.data.auth

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthTransitionExecutorTest {

    @Test
    fun queuedCancel_transitionsToCancelledAndNeverRunsAction() = runTest {
        val executor = AuthTransitionExecutor()
        val firstStarted = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val first = executor.submit {
            firstStarted.countDown()
            releaseFirst.await(5, TimeUnit.SECONDS)
            "first"
        }
        val secondRuns = AtomicInteger()

        val second: AuthTask<String>
        try {
            assertTrue(firstStarted.await(5, TimeUnit.SECONDS))
            assertEquals(AuthTaskState.RUNNING, first.state.get())

            second = executor.submit {
                secondRuns.incrementAndGet()
                "second"
            }
            assertEquals(AuthTaskState.QUEUED, second.state.get())

            val waiter = launch(start = CoroutineStart.UNDISPATCHED) {
                executor.await(second)
            }
            waiter.cancelAndJoin()

            assertEquals(AuthTaskState.CANCELLED, second.state.get())
        } finally {
            releaseFirst.countDown()
        }

        val barrier = executor.submit { "barrier" }
        assertEquals("barrier", executor.await(barrier))
        assertEquals("first", executor.await(first))
        assertEquals(0, secondRuns.get())
        assertEquals(AuthTaskState.CANCELLED, second.state.get())
    }

    @Test
    fun runningCancel_doesNotInterruptAndTaskCompletes() = runTest {
        val executor = AuthTransitionExecutor()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val actionRuns = AtomicInteger()
        val task = executor.submit {
            actionRuns.incrementAndGet()
            started.countDown()
            release.await(5, TimeUnit.SECONDS)
            "done"
        }
        val waiter = async(start = CoroutineStart.UNDISPATCHED) {
            executor.await(task)
        }

        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            assertEquals(AuthTaskState.RUNNING, task.state.get())

            waiter.cancelAndJoin()

            assertEquals(AuthTaskState.RUNNING, task.state.get())
            assertFalse(task.future.isDone)
            assertFalse(task.cancelIfQueued())
        } finally {
            release.countDown()
        }

        assertEquals("done", task.future.get(5, TimeUnit.SECONDS))
        assertEquals(AuthTaskState.COMPLETED, task.state.get())
        assertEquals(1, actionRuns.get())
    }

    @Test
    fun cancellationBeforeWorkerStarts_taskIsSkipped() = runTest {
        val gate = Any()
        val executor = AuthTransitionExecutor(gateLock = gate)
        val actionRuns = AtomicInteger()

        val task = synchronized(gate) {
            val submitted = executor.submit {
                actionRuns.incrementAndGet()
                "should-not-run"
            }
            assertEquals(AuthTaskState.QUEUED, submitted.state.get())
            assertTrue(submitted.cancelIfQueued())
            submitted
        }

        val barrier = executor.submit { "barrier" }
        assertEquals("barrier", executor.await(barrier))
        assertEquals(0, actionRuns.get())
        assertEquals(AuthTaskState.CANCELLED, task.state.get())
    }

    @Test
    fun cancellationAfterWorkerWins_runningTaskStillExecutes() = runTest {
        val executor = AuthTransitionExecutor()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val task = executor.submit {
            started.countDown()
            release.await(5, TimeUnit.SECONDS)
            7
        }

        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            assertEquals(AuthTaskState.RUNNING, task.state.get())
            assertFalse(task.cancelIfQueued())
        } finally {
            release.countDown()
        }

        assertEquals(7, task.future.get(5, TimeUnit.SECONDS))
        assertEquals(AuthTaskState.COMPLETED, task.state.get())
    }

    @Test
    fun recoverableException_propagatesAndWorkerContinuesWithNextTask() = runTest {
        val executor = AuthTransitionExecutor()
        val failing = executor.submit<Int> {
            throw IllegalStateException("boom")
        }

        var caught: Throwable? = null
        try {
            executor.await(failing)
        } catch (error: Throwable) {
            caught = error
        }

        assertTrue(caught is IllegalStateException)
        assertEquals("boom", caught?.message)
        assertEquals(AuthTaskState.COMPLETED, failing.state.get())

        val next = executor.submit { 42 }
        assertEquals(42, executor.await(next))
        assertEquals(AuthTaskState.COMPLETED, next.state.get())
    }

    @Test
    fun fatalError_isNotAbsorbedAndReachesUncaughtHandlerAndExecutorContinues() = runTest {
        val fatal = AssertionError("fatal")
        val uncaught = AtomicReference<Throwable?>()
        val uncaughtSeen = CountDownLatch(1)
        val handlerCalls = AtomicInteger()
        val executor = AuthTransitionExecutor(
            uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, error ->
                handlerCalls.incrementAndGet()
                uncaught.set(error)
                uncaughtSeen.countDown()
            }
        )
        val fatalStarted = CountDownLatch(1)
        val releaseFatal = CountDownLatch(1)
        val task = executor.submit<Int> {
            fatalStarted.countDown()
            releaseFatal.await(5, TimeUnit.SECONDS)
            throw fatal
        }

        try {
            assertTrue(fatalStarted.await(5, TimeUnit.SECONDS))
        } finally {
            // Enfileirada antes do Error: também não pode ficar presa.
            val preQueued = executor.submit { "pre-queued" }
            releaseFatal.countDown()

            var caught: Throwable? = null
            try {
                executor.await(task)
            } catch (error: Throwable) {
                caught = error
            }

            assertSame(fatal, caught)
            assertEquals(AuthTaskState.COMPLETED, task.state.get())
            assertTrue(uncaughtSeen.await(5, TimeUnit.SECONDS))
            assertSame(fatal, uncaught.get())
            assertEquals(1, handlerCalls.get())
            assertEquals("pre-queued", executor.await(preQueued))
            assertEquals(AuthTaskState.COMPLETED, preQueued.state.get())

            val next = executor.submit { 42 }
            assertEquals(42, executor.await(next))
            assertEquals(AuthTaskState.COMPLETED, next.state.get())
        }
    }

    @Test
    fun throwingUncaughtHandler_doesNotStopExecutor() = runTest {
        val fatal = AssertionError("fatal")
        val handlerCalls = AtomicInteger()
        val handlerInvoked = CountDownLatch(1)
        val executor = AuthTransitionExecutor(
            uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, _ ->
                handlerCalls.incrementAndGet()
                handlerInvoked.countDown()
                throw IllegalStateException("handler failed")
            }
        )
        val task = executor.submit<Int> { throw fatal }

        var caught: Throwable? = null
        try {
            executor.await(task)
        } catch (error: Throwable) {
            caught = error
        }

        assertSame(fatal, caught)
        assertEquals(AuthTaskState.COMPLETED, task.state.get())
        assertTrue(handlerInvoked.await(5, TimeUnit.SECONDS))
        assertEquals(1, handlerCalls.get())
        val next = executor.submit { 42 }
        assertEquals(42, executor.await(next))
        assertEquals(AuthTaskState.COMPLETED, next.state.get())
    }

    @Test
    fun reentrantSubmitFromWorkerThread_isRejected() = runTest {
        val executor = AuthTransitionExecutor()
        var reentrancyError: Throwable? = null
        val task = executor.submit {
            try {
                executor.submit { "nested" }
            } catch (error: Throwable) {
                reentrancyError = error
            }
            "outer"
        }

        assertEquals("outer", executor.await(task))
        assertTrue(reentrancyError is AuthReentrancyException)
        assertEquals(AuthTaskState.COMPLETED, task.state.get())
    }
}
