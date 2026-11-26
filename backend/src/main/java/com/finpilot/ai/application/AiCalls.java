package com.finpilot.ai.application;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.stereotype.Component;

import com.finpilot.config.AiProperties;

import jakarta.annotation.PreDestroy;

/**
 * Runs provider calls on their own threads with a hard time limit and a cap on how many run at once, for all AI features
 * together. Callers hold no database transaction while they wait.
 */
@Component
class AiCalls {

    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final Semaphore slots;
    private final long timeoutMs;

    AiCalls(AiProperties properties) {
        this.slots = new Semaphore(properties.maxConcurrent());
        this.timeoutMs = properties.timeout().toMillis();
    }

    boolean tryAcquire() {
        return slots.tryAcquire();
    }

    void release() {
        slots.release();
    }

    /** The call is interrupted when it takes too long or this thread is interrupted. */
    <T> T run(Callable<T> call) throws TimeoutException, InterruptedException, ExecutionException {
        Future<T> future = executor.submit(call);
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        }
        catch (TimeoutException | InterruptedException ex) {
            future.cancel(true);
            throw ex;
        }
    }

    @PreDestroy
    void shutDown() {
        executor.shutdownNow();
    }
}
