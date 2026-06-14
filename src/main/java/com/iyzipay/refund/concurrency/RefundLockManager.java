package com.iyzipay.refund.concurrency;

import com.iyzipay.refund.error.RefundErrorCode;
import com.iyzipay.refund.error.RefundException;
import com.iyzipay.refund.model.RefundContext;
import com.iyzipay.refund.model.RefundRequest;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

public class RefundLockManager {

    private final ConcurrentHashMap<String, PaymentLock> paymentLocks;
    private final long defaultLockTimeoutMs;
    private final int maxConcurrentLocks;
    private final AtomicInteger activeLockCount;

    public RefundLockManager() {
        this(30000L, 1000);
    }

    public RefundLockManager(long defaultLockTimeoutMs, int maxConcurrentLocks) {
        this.paymentLocks = new ConcurrentHashMap<>();
        this.defaultLockTimeoutMs = defaultLockTimeoutMs;
        this.maxConcurrentLocks = maxConcurrentLocks;
        this.activeLockCount = new AtomicInteger(0);
    }

    public LockHandle acquireLock(RefundRequest request, RefundContext context) {
        return acquireLock(request, context, defaultLockTimeoutMs);
    }

    public LockHandle acquireLock(RefundRequest request, RefundContext context, long timeoutMs) {
        String paymentId = request.getPaymentId();
        if (paymentId == null) {
            throw new RefundException(RefundErrorCode.INVALID_PAYMENT_ID,
                    "cannot acquire lock without paymentId");
        }

        if (activeLockCount.get() >= maxConcurrentLocks) {
            throw new RefundException(RefundErrorCode.CONCURRENT_LIMIT_EXCEEDED,
                    "max concurrent locks: " + maxConcurrentLocks);
        }

        PaymentLock paymentLock = paymentLocks.computeIfAbsent(paymentId, k -> {
            activeLockCount.incrementAndGet();
            return new PaymentLock(k);
        });

        try {
            boolean acquired = paymentLock.tryLock(timeoutMs, TimeUnit.MILLISECONDS, request);
            if (!acquired) {
                throw new RefundException(RefundErrorCode.REFUND_LOCK_TIMEOUT,
                        "timeout waiting for lock on payment: " + paymentId
                                + ", holder: " + paymentLock.getCurrentHolder(),
                        paymentId, request.getPaymentTransactionId());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RefundException(RefundErrorCode.REFUND_LOCK_ACQUISITION_FAILED,
                    "interrupted while acquiring lock", paymentId,
                    request.getPaymentTransactionId(), e);
        }

        context.setLockHolderRequestId(request.getRequestId());
        context.setLockAcquiredAt(System.currentTimeMillis());

        return new LockHandle(paymentId, request.getRequestId(), paymentLock, context);
    }

    public boolean isLocked(String paymentId) {
        PaymentLock lock = paymentLocks.get(paymentId);
        return lock != null && lock.isLocked();
    }

    public String getLockHolder(String paymentId) {
        PaymentLock lock = paymentLocks.get(paymentId);
        return lock != null ? lock.getCurrentHolder() : null;
    }

    public int getActiveLockCount() {
        return activeLockCount.get();
    }

    public void forceRelease(String paymentId) {
        PaymentLock lock = paymentLocks.remove(paymentId);
        if (lock != null) {
            lock.forceUnlock();
            activeLockCount.decrementAndGet();
        }
    }

    public void cleanupExpiredLocks() {
        long now = System.currentTimeMillis();
        paymentLocks.forEach((paymentId, lock) -> {
            if (lock.isExpired(now, defaultLockTimeoutMs)) {
                paymentLocks.remove(paymentId);
                activeLockCount.decrementAndGet();
            }
        });
    }

    private static class PaymentLock {
        private final String paymentId;
        private final ReentrantLock lock;
        private volatile String currentHolder;
        private volatile long acquiredAt;

        PaymentLock(String paymentId) {
            this.paymentId = paymentId;
            this.lock = new ReentrantLock(true);
        }

        boolean tryLock(long timeout, TimeUnit unit, RefundRequest request) throws InterruptedException {
            boolean acquired = lock.tryLock(timeout, unit);
            if (acquired) {
                currentHolder = request.getRequestId();
                acquiredAt = System.currentTimeMillis();
            }
            return acquired;
        }

        void unlock(String requestId) {
            if (requestId.equals(currentHolder)) {
                currentHolder = null;
                lock.unlock();
            }
        }

        void forceUnlock() {
            while (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
            currentHolder = null;
        }

        boolean isLocked() {
            return lock.isLocked();
        }

        String getCurrentHolder() {
            return currentHolder;
        }

        long getAcquiredAt() {
            return acquiredAt;
        }

        boolean isExpired(long now, long timeoutMs) {
            return !isLocked() && (now - acquiredAt) > timeoutMs * 2;
        }
    }

    public static class LockHandle implements AutoCloseable {
        private final String paymentId;
        private final String requestId;
        private final PaymentLock lock;
        private final RefundContext context;
        private volatile boolean released;

        LockHandle(String paymentId, String requestId, PaymentLock lock, RefundContext context) {
            this.paymentId = paymentId;
            this.requestId = requestId;
            this.lock = lock;
            this.context = context;
            this.released = false;
        }

        public void release() {
            if (!released) {
                released = true;
                lock.unlock(requestId);
                if (context != null) {
                    context.setLockHolderRequestId(null);
                    context.setLockAcquiredAt(0);
                    context.removePendingRequest(requestId);
                }
            }
        }

        @Override
        public void close() {
            release();
        }

        public String getPaymentId() {
            return paymentId;
        }

        public String getRequestId() {
            return requestId;
        }

        public boolean isReleased() {
            return released;
        }

        public long getHeldDurationMs() {
            return System.currentTimeMillis() - lock.getAcquiredAt();
        }
    }
}
