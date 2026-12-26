package com.OrderPulse.Dispatch.Service;

import com.OrderPulse.Order.Events.OrderReadyEvent;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Async dispatch queue worker so rider matching never runs inside an HTTP request.
 * Deduplicates queued order IDs and enqueues after transaction commit.
 */
@Component
@Slf4j
public class DispatchQueueWorker {

    private static final int WORKER_THREADS = 4;

    private final DispatchService dispatchService;
    private final BlockingQueue<UUID> queue = new LinkedBlockingQueue<>();
    private final Set<UUID> inQueue = ConcurrentHashMap.newKeySet();
    private ExecutorService executor;
    private volatile boolean running = true;

    public DispatchQueueWorker(@Lazy DispatchService dispatchService) {
        this.dispatchService = dispatchService;
    }

    @PostConstruct
    public void start() {
        this.executor = Executors.newFixedThreadPool(WORKER_THREADS, runnable -> {
            Thread t = new Thread(runnable, "dispatch-worker");
            t.setDaemon(true);
            return t;
        });
        for (int i = 0; i < WORKER_THREADS; i++) {
            executor.submit(this::runLoop);
        }
        log.info("Started {} async dispatch workers", WORKER_THREADS);
    }

    @PreDestroy
    public void stop() {
        running = false;
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderReady(OrderReadyEvent event) {
        enqueue(event.orderId());
    }

    /**
     * Enqueues the order only after the current transaction commits (or immediately if none is active).
     */
    public void enqueueAfterCommit(UUID orderId) {
        if (orderId == null) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    enqueue(orderId);
                }
            });
        } else {
            enqueue(orderId);
        }
    }

    public boolean enqueue(UUID orderId) {
        if (orderId == null) {
            return false;
        }
        if (inQueue.add(orderId)) {
            queue.offer(orderId);
            return true;
        }
        return false;
    }

    public int getQueueSize() {
        return queue.size();
    }

    private void runLoop() {
        while (running && !Thread.currentThread().isInterrupted()) {
            try {
                UUID orderId = queue.poll(500, TimeUnit.MILLISECONDS);
                if (orderId != null) {
                    inQueue.remove(orderId);
                    dispatchService.dispatchOrder(orderId);
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception ex) {
                log.error("Error processing dispatch queue item", ex);
            }
        }
    }
}
