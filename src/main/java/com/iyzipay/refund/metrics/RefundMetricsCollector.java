package com.iyzipay.refund.metrics;

import com.iyzipay.refund.arbitration.ArbitrationResult;
import com.iyzipay.refund.error.RefundErrorCode;
import com.iyzipay.refund.model.RefundRequest;
import com.iyzipay.refund.priority.RefundPriority;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

public class RefundMetricsCollector {

    private final LongAdder totalRefundRequests;
    private final LongAdder totalCancelRequests;
    private final LongAdder successfulRefunds;
    private final LongAdder successfulCancels;
    private final LongAdder failedRefunds;
    private final LongAdder failedCancels;
    private final LongAdder queuedRequests;
    private final LongAdder preemptedRequests;
    private final LongAdder rejectedRequests;
    private final LongAdder conflictDetected;
    private final LongAdder lockAcquisitions;
    private final LongAdder lockContentions;
    private final LongAdder lockTimeouts;
    private final LongAdder compensationTasksCreated;
    private final LongAdder compensationTasksCompleted;
    private final LongAdder compensationTasksFailed;

    private final ConcurrentHashMap<RefundErrorCode, LongAdder> errorCounts;
    private final ConcurrentHashMap<RefundPriority, LongAdder> priorityCounts;
    private final ConcurrentHashMap<String, LongAdder> customCounters;

    private final AtomicLong totalRefundLatencyNs;
    private final AtomicLong totalCancelLatencyNs;
    private final AtomicLong totalLockWaitMs;
    private final AtomicLong maxRefundLatencyNs;
    private final AtomicLong maxCancelLatencyNs;

    private final ConcurrentHashMap<String, Instant> inFlightRequests;
    private final Instant startTime;

    public RefundMetricsCollector() {
        this.totalRefundRequests = new LongAdder();
        this.totalCancelRequests = new LongAdder();
        this.successfulRefunds = new LongAdder();
        this.successfulCancels = new LongAdder();
        this.failedRefunds = new LongAdder();
        this.failedCancels = new LongAdder();
        this.queuedRequests = new LongAdder();
        this.preemptedRequests = new LongAdder();
        this.rejectedRequests = new LongAdder();
        this.conflictDetected = new LongAdder();
        this.lockAcquisitions = new LongAdder();
        this.lockContentions = new LongAdder();
        this.lockTimeouts = new LongAdder();
        this.compensationTasksCreated = new LongAdder();
        this.compensationTasksCompleted = new LongAdder();
        this.compensationTasksFailed = new LongAdder();

        this.errorCounts = new ConcurrentHashMap<>();
        this.priorityCounts = new ConcurrentHashMap<>();
        this.customCounters = new ConcurrentHashMap<>();

        this.totalRefundLatencyNs = new AtomicLong(0);
        this.totalCancelLatencyNs = new AtomicLong(0);
        this.totalLockWaitMs = new AtomicLong(0);
        this.maxRefundLatencyNs = new AtomicLong(0);
        this.maxCancelLatencyNs = new AtomicLong(0);

        this.inFlightRequests = new ConcurrentHashMap<>();
        this.startTime = Instant.now();
    }

    public void recordRefundRequest(RefundRequest request) {
        if (request.isCancel()) {
            totalCancelRequests.increment();
        } else {
            totalRefundRequests.increment();
        }
        recordPriority(request.getPriority());
        inFlightRequests.put(request.getRequestId(), Instant.now());
    }

    public void recordRefundSuccess(RefundRequest request, long latencyNs) {
        if (request.isCancel()) {
            successfulCancels.increment();
            totalCancelLatencyNs.addAndGet(latencyNs);
            updateMax(maxCancelLatencyNs, latencyNs);
        } else {
            successfulRefunds.increment();
            totalRefundLatencyNs.addAndGet(latencyNs);
            updateMax(maxRefundLatencyNs, latencyNs);
        }
        inFlightRequests.remove(request.getRequestId());
    }

    public void recordRefundFailure(RefundRequest request, RefundErrorCode errorCode) {
        if (request.isCancel()) {
            failedCancels.increment();
        } else {
            failedRefunds.increment();
        }
        recordError(errorCode);
        inFlightRequests.remove(request.getRequestId());
    }

    public void recordArbitrationResult(ArbitrationResult result) {
        switch (result.getStatus()) {
            case QUEUED:
                queuedRequests.increment();
                break;
            case PREEMPTED:
                preemptedRequests.increment();
                break;
            case REJECTED:
                rejectedRequests.increment();
                if (result.getRejectErrorCode() != null) {
                    recordError(result.getRejectErrorCode());
                }
                break;
            case ACCEPTED:
            default:
                break;
        }
    }

    public void recordConflictDetected() {
        conflictDetected.increment();
    }

    public void recordLockAcquisition(long waitMs) {
        lockAcquisitions.increment();
        totalLockWaitMs.addAndGet(waitMs);
    }

    public void recordLockContention() {
        lockContentions.increment();
    }

    public void recordLockTimeout() {
        lockTimeouts.increment();
    }

    public void recordCompensationCreated() {
        compensationTasksCreated.increment();
    }

    public void recordCompensationCompleted() {
        compensationTasksCompleted.increment();
    }

    public void recordCompensationFailed() {
        compensationTasksFailed.increment();
    }

    private void recordError(RefundErrorCode errorCode) {
        errorCounts.computeIfAbsent(errorCode, k -> new LongAdder()).increment();
    }

    private void recordPriority(RefundPriority priority) {
        priorityCounts.computeIfAbsent(priority, k -> new LongAdder()).increment();
    }

    private void updateMax(AtomicLong currentMax, long value) {
        long prev;
        do {
            prev = currentMax.get();
            if (value <= prev) {
                return;
            }
        } while (!currentMax.compareAndSet(prev, value));
    }

    public void incrementCustom(String name) {
        customCounters.computeIfAbsent(name, k -> new LongAdder()).increment();
    }

    public MetricsSnapshot snapshot() {
        long totalRefund = totalRefundRequests.sum();
        long totalCancel = totalCancelRequests.sum();
        long successRefund = successfulRefunds.sum();
        long successCancel = successfulCancels.sum();
        long failRefund = failedRefunds.sum();
        long failCancel = failedCancels.sum();
        long locks = lockAcquisitions.sum();

        return new MetricsSnapshot(
                startTime,
                Instant.now(),
                totalRefund,
                totalCancel,
                successRefund,
                successCancel,
                failRefund,
                failCancel,
                queuedRequests.sum(),
                preemptedRequests.sum(),
                rejectedRequests.sum(),
                conflictDetected.sum(),
                locks,
                lockContentions.sum(),
                lockTimeouts.sum(),
                compensationTasksCreated.sum(),
                compensationTasksCompleted.sum(),
                compensationTasksFailed.sum(),
                inFlightRequests.size(),
                totalRefund > 0 ? (double) totalRefundLatencyNs.get() / totalRefund / 1_000_000.0 : 0.0,
                totalCancel > 0 ? (double) totalCancelLatencyNs.get() / totalCancel / 1_000_000.0 : 0.0,
                (double) maxRefundLatencyNs.get() / 1_000_000.0,
                (double) maxCancelLatencyNs.get() / 1_000_000.0,
                locks > 0 ? (double) totalLockWaitMs.get() / locks : 0.0,
                copyCounters(errorCounts),
                copyCounters(priorityCounts),
                copyCounters(customCounters)
        );
    }

    private <K> ConcurrentHashMap<K, Long> copyCounters(ConcurrentHashMap<K, LongAdder> source) {
        ConcurrentHashMap<K, Long> result = new ConcurrentHashMap<>();
        source.forEach((k, v) -> result.put(k, v.sum()));
        return result;
    }

    public static class MetricsSnapshot {
        private final Instant startTime;
        private final Instant collectedAt;
        private final long totalRefundRequests;
        private final long totalCancelRequests;
        private final long successfulRefunds;
        private final long successfulCancels;
        private final long failedRefunds;
        private final long failedCancels;
        private final long queuedRequests;
        private final long preemptedRequests;
        private final long rejectedRequests;
        private final long conflictDetected;
        private final long lockAcquisitions;
        private final long lockContentions;
        private final long lockTimeouts;
        private final long compensationTasksCreated;
        private final long compensationTasksCompleted;
        private final long compensationTasksFailed;
        private final int inFlightRequests;
        private final double avgRefundLatencyMs;
        private final double avgCancelLatencyMs;
        private final double maxRefundLatencyMs;
        private final double maxCancelLatencyMs;
        private final double avgLockWaitMs;
        private final ConcurrentHashMap<RefundErrorCode, Long> errorBreakdown;
        private final ConcurrentHashMap<RefundPriority, Long> priorityBreakdown;
        private final ConcurrentHashMap<String, Long> customCounters;

        MetricsSnapshot(Instant startTime, Instant collectedAt,
                        long totalRefundRequests, long totalCancelRequests,
                        long successfulRefunds, long successfulCancels,
                        long failedRefunds, long failedCancels,
                        long queuedRequests, long preemptedRequests, long rejectedRequests,
                        long conflictDetected,
                        long lockAcquisitions, long lockContentions, long lockTimeouts,
                        long compensationTasksCreated, long compensationTasksCompleted,
                        long compensationTasksFailed,
                        int inFlightRequests,
                        double avgRefundLatencyMs, double avgCancelLatencyMs,
                        double maxRefundLatencyMs, double maxCancelLatencyMs,
                        double avgLockWaitMs,
                        ConcurrentHashMap<RefundErrorCode, Long> errorBreakdown,
                        ConcurrentHashMap<RefundPriority, Long> priorityBreakdown,
                        ConcurrentHashMap<String, Long> customCounters) {
            this.startTime = startTime;
            this.collectedAt = collectedAt;
            this.totalRefundRequests = totalRefundRequests;
            this.totalCancelRequests = totalCancelRequests;
            this.successfulRefunds = successfulRefunds;
            this.successfulCancels = successfulCancels;
            this.failedRefunds = failedRefunds;
            this.failedCancels = failedCancels;
            this.queuedRequests = queuedRequests;
            this.preemptedRequests = preemptedRequests;
            this.rejectedRequests = rejectedRequests;
            this.conflictDetected = conflictDetected;
            this.lockAcquisitions = lockAcquisitions;
            this.lockContentions = lockContentions;
            this.lockTimeouts = lockTimeouts;
            this.compensationTasksCreated = compensationTasksCreated;
            this.compensationTasksCompleted = compensationTasksCompleted;
            this.compensationTasksFailed = compensationTasksFailed;
            this.inFlightRequests = inFlightRequests;
            this.avgRefundLatencyMs = avgRefundLatencyMs;
            this.avgCancelLatencyMs = avgCancelLatencyMs;
            this.maxRefundLatencyMs = maxRefundLatencyMs;
            this.maxCancelLatencyMs = maxCancelLatencyMs;
            this.avgLockWaitMs = avgLockWaitMs;
            this.errorBreakdown = errorBreakdown;
            this.priorityBreakdown = priorityBreakdown;
            this.customCounters = customCounters;
        }

        public Instant getStartTime() { return startTime; }
        public Instant getCollectedAt() { return collectedAt; }
        public long getTotalRefundRequests() { return totalRefundRequests; }
        public long getTotalCancelRequests() { return totalCancelRequests; }
        public long getSuccessfulRefunds() { return successfulRefunds; }
        public long getSuccessfulCancels() { return successfulCancels; }
        public long getFailedRefunds() { return failedRefunds; }
        public long getFailedCancels() { return failedCancels; }
        public long getQueuedRequests() { return queuedRequests; }
        public long getPreemptedRequests() { return preemptedRequests; }
        public long getRejectedRequests() { return rejectedRequests; }
        public long getConflictDetected() { return conflictDetected; }
        public long getLockAcquisitions() { return lockAcquisitions; }
        public long getLockContentions() { return lockContentions; }
        public long getLockTimeouts() { return lockTimeouts; }
        public long getCompensationTasksCreated() { return compensationTasksCreated; }
        public long getCompensationTasksCompleted() { return compensationTasksCompleted; }
        public long getCompensationTasksFailed() { return compensationTasksFailed; }
        public int getInFlightRequests() { return inFlightRequests; }
        public double getAvgRefundLatencyMs() { return avgRefundLatencyMs; }
        public double getAvgCancelLatencyMs() { return avgCancelLatencyMs; }
        public double getMaxRefundLatencyMs() { return maxRefundLatencyMs; }
        public double getMaxCancelLatencyMs() { return maxCancelLatencyMs; }
        public double getAvgLockWaitMs() { return avgLockWaitMs; }
        public ConcurrentHashMap<RefundErrorCode, Long> getErrorBreakdown() { return errorBreakdown; }
        public ConcurrentHashMap<RefundPriority, Long> getPriorityBreakdown() { return priorityBreakdown; }
        public ConcurrentHashMap<String, Long> getCustomCounters() { return customCounters; }

        public Duration getUptime() {
            return Duration.between(startTime, collectedAt);
        }

        public double getRefundSuccessRate() {
            long total = totalRefundRequests;
            return total > 0 ? (double) successfulRefunds / total : 0.0;
        }

        public double getCancelSuccessRate() {
            long total = totalCancelRequests;
            return total > 0 ? (double) successfulCancels / total : 0.0;
        }

        public double getCompensationSuccessRate() {
            long created = compensationTasksCreated;
            return created > 0 ? (double) compensationTasksCompleted / created : 0.0;
        }
    }
}
