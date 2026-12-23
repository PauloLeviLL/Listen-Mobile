package com.paulolevill.listen.mobile.data.auth

import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.ExecutionException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.suspendCancellableCoroutine

internal enum class AuthTaskState {
    QUEUED,
    RUNNING,
    COMPLETED,
    CANCELLED
}

internal class AuthTask<T>(
    internal val canStart: () -> Boolean,
    internal val action: () -> T
) {
    internal val state = AtomicReference(AuthTaskState.QUEUED)
    internal val future = CompletableFuture<T>()

    internal fun cancelIfQueued(): Boolean {
        if (!state.compareAndSet(AuthTaskState.QUEUED, AuthTaskState.CANCELLED)) {
            return false
        }

        future.completeExceptionally(
            AuthTransitionCancelledException("Transição de autenticação cancelada antes de iniciar.")
        )
        return true
    }

    internal fun markRunning(): Boolean =
        state.compareAndSet(AuthTaskState.QUEUED, AuthTaskState.RUNNING)

    internal fun markCompleted(): Boolean =
        state.compareAndSet(AuthTaskState.RUNNING, AuthTaskState.COMPLETED) ||
            state.compareAndSet(AuthTaskState.QUEUED, AuthTaskState.COMPLETED)
}

internal class AuthReentrancyException(message: String) : IllegalStateException(message)

internal class AuthTransitionCancelledException(message: String) : CancellationException(message)

/**
 * Executor serial de transições de autenticação.
 *
 * A thread dedicada é daemon e vive durante todo o processo; não há shutdown
 * no uso normal. Tarefas em QUEUED podem ser canceladas atomicamente, mas uma
 * tarefa RUNNING sempre termina sua ação para não interromper persistência já
 * iniciada.
 */
internal class AuthTransitionExecutor(
    private val gateLock: Any = Any(),
    uncaughtExceptionHandler: Thread.UncaughtExceptionHandler? = null
) {

    private val queue = LinkedBlockingQueue<AuthTask<*>>()

    @Volatile
    private var workerThread: Thread? = null

    init {
        Thread({ runWorker() }, THREAD_NAME).apply {
            isDaemon = true
            if (uncaughtExceptionHandler != null) {
                setUncaughtExceptionHandler(uncaughtExceptionHandler)
            }
            start()
        }
    }

    internal fun checkNotWorkerThread(operation: String) {
        if (Thread.currentThread() === workerThread) {
            throw AuthReentrancyException(
                "$operation não pode ser chamado da thread do executor de autenticação."
            )
        }
    }

    internal fun <T> submit(
        canStart: () -> Boolean = { true },
        action: () -> T
    ): AuthTask<T> {
        checkNotWorkerThread("submeter transição")
        val task = AuthTask(canStart, action)
        queue.add(task)
        return task
    }

    @OptIn(InternalCoroutinesApi::class)
    internal suspend fun <T> await(task: AuthTask<T>): T =
        suspendCancellableCoroutine<Result<T>> { continuation ->
            task.future.whenComplete { value, error ->
                val result = if (error == null) {
                    Result.success(value)
                } else {
                    Result.failure(unwrapCompletion(error))
                }
                val token = continuation.tryResume(result)
                if (token != null) {
                    continuation.completeResume(token)
                }
            }

            continuation.invokeOnCancellation {
                // Nunca cancela o Future: se a tarefa já está RUNNING, ela
                // precisa concluir persistência e publicação.
                task.cancelIfQueued()
            }
        }.getOrThrow()

    internal fun <T> awaitBlocking(task: AuthTask<T>): T {
        checkNotWorkerThread("aguardar transição")
        try {
            return task.future.get()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            task.cancelIfQueued()
            throw AuthTransitionCancelledException("Espera pela transição interrompida.")
        } catch (e: ExecutionException) {
            throw unwrapCompletion(e)
        }
    }

    private fun runWorker() {
        workerThread = Thread.currentThread()

        while (true) {
            val task = try {
                queue.take()
            } catch (_: InterruptedException) {
                continue
            }

            try {
                runTask(task)
            } catch (error: Error) {
                reportFatalError(error)
            }
        }
    }

    private fun reportFatalError(error: Error) {
        val thread = Thread.currentThread()
        val handler = thread.uncaughtExceptionHandler
            ?: Thread.getDefaultUncaughtExceptionHandler()
        if (handler != null) {
            try {
                handler.uncaughtException(thread, error)
            } catch (_: Throwable) {
                // Falha no handler não pode interromper o loop serial.
            }
        }
    }

    private fun runTask(task: AuthTask<*>) {
        val started = try {
            synchronized(gateLock) {
                if (!task.canStart()) {
                    task.cancelIfQueued()
                    false
                } else {
                    task.markRunning()
                }
            }
        } catch (e: Exception) {
            task.markCompleted()
            task.future.completeExceptionally(e)
            return
        } catch (e: Error) {
            task.markCompleted()
            task.future.completeExceptionally(e)
            throw e
        }

        if (!started) return

        try {
            @Suppress("UNCHECKED_CAST")
            val typedTask = task as AuthTask<Any?>
            val result = typedTask.action()
            task.markCompleted()
            typedTask.future.complete(result)
        } catch (e: Exception) {
            task.markCompleted()
            task.future.completeExceptionally(e)
        } catch (e: Error) {
            task.markCompleted()
            task.future.completeExceptionally(e)
            throw e
        }
    }

    private fun unwrapCompletion(error: Throwable): Throwable {
        var current = error
        while (
            (current is CompletionException || current is ExecutionException) &&
            current.cause != null
        ) {
            current = current.cause!!
        }
        return current
    }

    companion object {
        private const val THREAD_NAME = "listen-auth-transition"
    }
}
