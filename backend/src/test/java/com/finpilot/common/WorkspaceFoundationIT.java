package com.finpilot.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import com.finpilot.common.idempotency.IdempotencyService;
import com.finpilot.common.idempotency.IdempotencyService.IdempotentResult;
import com.finpilot.common.sequence.DocumentSequence;
import com.finpilot.common.sequence.WorkspaceSequenceService;
import com.finpilot.common.web.ApiException;
import com.finpilot.support.CleanTestDatabaseConfig;
import com.finpilot.support.DemoApiClient;
import com.finpilot.support.TestSessions;

/**
 * Document-number sequences and idempotency keys against real PostgreSQL, including concurrency.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CleanTestDatabaseConfig.class)
class WorkspaceFoundationIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private WorkspaceSequenceService sequences;

    @Autowired
    private IdempotencyService idempotency;

    private UUID workspaceA;
    private UUID workspaceB;

    @BeforeEach
    void setUp() {
        DemoApiClient api = new DemoApiClient(port);
        workspaceA = TestSessions.workspaceOf(jdbc, api.startDemo().token());
        workspaceB = TestSessions.workspaceOf(jdbc, api.startDemo().token());
    }

    // --- sequences ---

    @Test
    void concurrentRequestsNeverReceiveTheSameNumber() throws Exception {
        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Long>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                Callable<Long> task = () -> {
                    start.await();
                    return tx.execute(status -> sequences.next(workspaceA, DocumentSequence.PURCHASE_ORDER));
                };
                results.add(pool.submit(task));
            }
            start.countDown(); // release all threads at once
            List<Long> numbers = new ArrayList<>();
            for (Future<Long> result : results) {
                numbers.add(result.get(30, TimeUnit.SECONDS));
            }
            // The seed already took some numbers, so assert a gap-free block of distinct values, wherever it starts.
            long first = numbers.stream().mapToLong(Long::longValue).min().orElseThrow();
            assertThat(numbers).containsExactlyInAnyOrderElementsOf(
                    LongStream.range(first, first + threads).boxed().toList());
        }
        finally {
            pool.shutdownNow();
        }
    }

    @Test
    void sequencesAreIndependentPerWorkspaceAndPerDocumentType() {
        assertThat(sequences.nextNumber(workspaceA, DocumentSequence.INVOICE)).isEqualTo("AP-000008"); // seed v8: AP-000001..7
        assertThat(sequences.nextNumber(workspaceA, DocumentSequence.INVOICE)).isEqualTo("AP-000009");
        // The seed already posted GR-000001..GR-000005 in every workspace.
        assertThat(sequences.nextNumber(workspaceA, DocumentSequence.GOODS_RECEIPT)).isEqualTo("GR-000006");
        assertThat(sequences.nextNumber(workspaceB, DocumentSequence.INVOICE)).isEqualTo("AP-000008");
    }

    // --- idempotency ---

    record Created(String number) {
    }

    @Test
    void sameKeyAndRequestReplaysWithoutRunningTheActionAgain() {
        AtomicInteger executions = new AtomicInteger();

        IdempotentResult<Created> first = execute(workspaceA, "receipt-key-0001", "POST /receipts {qty:4}",
                () -> new Created("GR-00000" + executions.incrementAndGet()));
        IdempotentResult<Created> retry = execute(workspaceA, "receipt-key-0001", "POST /receipts {qty:4}",
                () -> new Created("GR-00000" + executions.incrementAndGet()));

        assertThat(executions).hasValue(1);
        assertThat(first.replayed()).isFalse();
        assertThat(retry.replayed()).isTrue();
        assertThat(retry.body()).isEqualTo(first.body());
        assertThat(retry.status()).isEqualTo(201);
    }

    @Test
    void sameKeyWithADifferentRequestIsRejected() {
        execute(workspaceA, "receipt-key-0002", "POST /receipts {qty:4}", () -> new Created("GR-000001"));

        assertThatThrownBy(() -> execute(workspaceA, "receipt-key-0002", "POST /receipts {qty:5}",
                () -> new Created("GR-000002")))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.code()).isEqualTo("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    void keysAreScopedToTheWorkspace() {
        execute(workspaceA, "shared-key-0003", "POST /receipts {qty:4}", () -> new Created("A"));
        IdempotentResult<Created> other = execute(workspaceB, "shared-key-0003", "POST /receipts {qty:9}",
                () -> new Created("B"));

        assertThat(other.replayed()).isFalse();
        assertThat(other.body().number()).isEqualTo("B");
    }

    @Test
    void failedActionReleasesTheKeySoACorrectedRetrySucceeds() {
        assertThatThrownBy(() -> execute(workspaceA, "retry-key-0004", "POST /receipts {qty:4}", () -> {
            throw ApiException.unprocessable("OVER_RECEIPT", "Too much");
        })).isInstanceOf(ApiException.class);

        IdempotentResult<Created> retry = execute(workspaceA, "retry-key-0004", "POST /receipts {qty:4}",
                () -> new Created("GR-000001"));
        assertThat(retry.replayed()).isFalse();
    }

    @Test
    void malformedKeysAreRejected() {
        assertThatThrownBy(() -> execute(workspaceA, "short", "x", () -> new Created("x")))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.code()).isEqualTo("INVALID_IDEMPOTENCY_KEY"));
    }

    private IdempotentResult<Created> execute(UUID workspace, String key, String fingerprint,
            java.util.function.Supplier<Created> action) {
        return tx.execute(status -> idempotency.execute(workspace, key, fingerprint, 201, Created.class, action));
    }
}
