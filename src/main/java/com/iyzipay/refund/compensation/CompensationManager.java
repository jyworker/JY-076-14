package com.iyzipay.refund.compensation;

import com.iyzipay.refund.error.RefundErrorCode;
import com.iyzipay.refund.error.RefundException;
import com.iyzipay.refund.model.RefundRequest;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public class CompensationManager {

    private ScheduledExecutorService scheduler;
    private final ConcurrentHashMap<String, CompensationTask> tasks;
    private final int maxRetryAttempts;
    private final long initialDelayMs;
    private final CompensationListener listener;
    private final AtomicInteger activeTasks;
    private volatile boolean running;

    public CompensationManager() {
        this(3, 5000L, null);
    }

    public CompensationManager(int maxRetryAttempts, long initialDelayMs, CompensationListener listener) {
        this.maxRetryAttempts = maxRetryAttempts;
        this.initialDelayMs = initialDelayMs;
        this.listener = listener;
        this.tasks = new ConcurrentHashMap<>();
        this.activeTasks = new AtomicInteger(0);
        this.running = false;
    }

    public synchronized void start() {
        if (!running) {
            this.scheduler = Executors.newScheduledThreadPool(
                    Runtime.getRuntime().availableProcessors(),
                    new ThreadFactory() {
                        private final AtomicInteger count = new AtomicInteger(0);

                        @Override
                        public Thread newThread(Runnable r) {
                            Thread t = new Thread(r, "refund-compensation-" + count.incrementAndGet());
                            t.setDaemon(true);
                            return t;
                        }
                    });
            running = true;
        }
    }

    public synchronized void shutdown() {
        if (running && scheduler != null) {
            scheduler.shutdown();
            try {
                if (!scheduler.awaitTermination(30, TimeUnit.SECONDS)) {
                    scheduler.shutdownNow();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                scheduler.shutdownNow();
            }
            running = false;
        }
    }

    public CompensationTask submit(CompensableAction action, RefundRequest request, RefundErrorCode failedErrorCode) {
        if (!running) {
            start();
        }

        String taskId = UUID.randomUUID().toString();
        CompensationTask task = new CompensationTask(taskId, action, request, failedErrorCode);
        tasks.put(taskId, task);
        activeTasks.incrementAndGet();

        scheduleRetry(task, 0);

        if (listener != null) {
            listener.onTaskCreated(task);
        }

        return task;
    }

    private void scheduleRetry(CompensationTask task, int attempt) {
        if (attempt >= maxRetryAttempts) {
            task.status = CompensationStatus.FAILED;
            task.failedAt = Instant.now();
            activeTasks.decrementAndGet();
            if (listener != null) {
                listener.onTaskFailed(task);
            }
            return;
        }

        long delay = calculateDelay(attempt);
        task.nextAttemptAt = Instant.ofEpochMilli(System.currentTimeMillis() + delay);

        scheduler.schedule(() -> executeCompensation(task, attempt), delay, TimeUnit.MILLISECONDS);
    }

    private long calculateDelay(int attempt) {
        return initialDelayMs * (1L << attempt);
    }

    private void executeCompensation(CompensationTask task, int attempt) {
        task.attemptCount.incrementAndGet();
        task.lastAttemptAt = Instant.now();

        try {
            boolean success = task.action.execute(task.request);
            if (success) {
                task.status = CompensationStatus.COMPLETED;
                task.completedAt = Instant.now();
                activeTasks.decrementAndGet();
                if (listener != null) {
                    listener.onTaskCompleted(task);
                }
            } else {
                scheduleRetry(task, attempt + 1);
            }
        } catch (Exception e) {
            task.lastError = e;
            if (listener != null) {
                listener.onTaskAttemptFailed(task, e, attempt);
            }
            scheduleRetry(task, attempt + 1);
        }
    }

    public CompensationTask getTask(String taskId) {
        return tasks.get(taskId);
    }

    public boolean cancelTask(String taskId) {
        CompensationTask task = tasks.get(taskId);
        if (task == null) {
            return false;
        }
        if (task.status.isTerminal()) {
            return false;
        }
        task.status = CompensationStatus.CANCELLED;
        task.cancelledAt = Instant.now();
        activeTasks.decrementAndGet();
        if (listener != null) {
            listener.onTaskCancelled(task);
        }
        return true;
    }

    public int getActiveTaskCount() {
        return activeTasks.get();
    }

    public int getTotalTaskCount() {
        return tasks.size();
    }

    @FunctionalInterface
    public interface CompensableAction {
        boolean execute(RefundRequest request) throws Exception;
    }

    public enum CompensationStatus {
        PENDING(false),
        RETRYING(false),
        COMPLETED(true),
        FAILED(true),
        CANCELLED(true);

        private final boolean terminal;

        CompensationStatus(boolean terminal) {
            this.terminal = terminal;
        }

        public boolean isTerminal() {
            return terminal;
        }
    }

    public static class CompensationTask {
        private final String taskId;
        private final transient CompensableAction action;
        private final RefundRequest request;
        private final RefundErrorCode originalErrorCode;
        private final AtomicInteger attemptCount;
        private volatile CompensationStatus status;
        private volatile Instant createdAt;
        private volatile Instant lastAttemptAt;
        private volatile Instant nextAttemptAt;
        private volatile Instant completedAt;
        private volatile Instant failedAt;
        private volatile Instant cancelledAt;
        private volatile transient Exception lastError;

        CompensationTask(String taskId, CompensableAction action, RefundRequest request,
                          RefundErrorCode originalErrorCode) {
            this.taskId = taskId;
            this.action = action;
            this.request = request;
            this.originalErrorCode = originalErrorCode;
            this.attemptCount = new AtomicInteger(0);
            this.status = CompensationStatus.PENDING;
            this.createdAt = Instant.now();
        }

        public String getTaskId() {
            return taskId;
        }

        public RefundRequest getRequest() {
            return request;
        }

        public RefundErrorCode getOriginalErrorCode() {
            return originalErrorCode;
        }

        public int getAttemptCount() {
            return attemptCount.get();
        }

        public CompensationStatus getStatus() {
            return status;
        }

        public Instant getCreatedAt() {
            return createdAt;
        }

        public Instant getLastAttemptAt() {
            return lastAttemptAt;
        }

        public Instant getNextAttemptAt() {
            return nextAttemptAt;
        }

        public Instant getCompletedAt() {
            return completedAt;
        }

        public Instant getFailedAt() {
            return failedAt;
        }

        public Instant getCancelledAt() {
            return cancelledAt;
        }

        public Exception getLastError() {
            return lastError;
        }

        public boolean isDone() {
            return status.isTerminal();
        }
    }

    public interface CompensationListener {
        void onTaskCreated(CompensationTask task);

        void onTaskCompleted(CompensationTask task);

        void onTaskFailed(CompensationTask task);

        void onTaskCancelled(CompensationTask task);

        void onTaskAttemptFailed(CompensationTask task, Exception error, int attempt);
    }

    public RefundException createCompensationFailure(CompensationTask task) {
        return new RefundException(
                task.originalErrorCode,
                "compensation task " + task.taskId
                        + " failed after " + task.attemptCount.get() + " attempts",
                task.request.getPaymentId(),
                task.request.getPaymentTransactionId(),
                task.lastError);
    }
}
