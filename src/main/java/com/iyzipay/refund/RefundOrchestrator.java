package com.iyzipay.refund;

import com.iyzipay.Options;
import com.iyzipay.model.Cancel;
import com.iyzipay.model.PaymentDetail;
import com.iyzipay.model.Refund;
import com.iyzipay.request.CreateCancelRequest;
import com.iyzipay.request.CreateRefundRequest;
import com.iyzipay.request.CreateRefundV2Request;
import com.iyzipay.refund.arbitration.ArbitrationResult;
import com.iyzipay.refund.arbitration.RefundConflictArbitrator;
import com.iyzipay.refund.compensation.CompensationManager;
import com.iyzipay.refund.concurrency.RefundLockManager;
import com.iyzipay.refund.error.RefundErrorCode;
import com.iyzipay.refund.error.RefundException;
import com.iyzipay.refund.metrics.RefundMetricsCollector;
import com.iyzipay.refund.model.RefundContext;
import com.iyzipay.refund.model.RefundRequest;
import com.iyzipay.refund.priority.DefaultPriorityStrategy;
import com.iyzipay.refund.priority.PriorityStrategy;
import com.iyzipay.refund.validation.RefundBalanceValidator;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

public class RefundOrchestrator {

    private final Options options;
    private final RefundBalanceValidator balanceValidator;
    private final RefundConflictArbitrator arbitrator;
    private final RefundLockManager lockManager;
    private final CompensationManager compensationManager;
    private final RefundMetricsCollector metrics;
    private final ConcurrentHashMap<String, RefundContext> contextCache;

    public RefundOrchestrator(Options options) {
        this(options, new DefaultPriorityStrategy(), null);
    }

    public RefundOrchestrator(Options options, PriorityStrategy priorityStrategy,
                              RefundConflictArbitrator.ConflictListener conflictListener) {
        this.options = options;
        this.balanceValidator = new RefundBalanceValidator();
        this.arbitrator = new RefundConflictArbitrator(priorityStrategy, conflictListener);
        this.lockManager = new RefundLockManager();
        this.compensationManager = new CompensationManager();
        this.metrics = new RefundMetricsCollector();
        this.contextCache = new ConcurrentHashMap<>();
        this.compensationManager.start();
    }

    public Refund executeRefund(CreateRefundRequest apiRequest, PaymentDetail paymentDetail) {
        RefundRequest request = RefundRequest.builder()
                .paymentTransactionId(apiRequest.getPaymentTransactionId())
                .amount(apiRequest.getPrice())
                .currency(apiRequest.getCurrency())
                .ip(apiRequest.getIp())
                .reason(apiRequest.getReason())
                .description(apiRequest.getDescription())
                .conversationId(apiRequest.getConversationId())
                .isCancel(false)
                .build();

        return doExecuteRefund(request, paymentDetail, () ->
                Refund.create(apiRequest, options));
    }

    public Refund executeRefundV2(CreateRefundV2Request apiRequest, PaymentDetail paymentDetail) {
        RefundRequest request = RefundRequest.builder()
                .paymentId(apiRequest.getPaymentId())
                .amount(apiRequest.getPrice())
                .ip(apiRequest.getIp())
                .conversationId(apiRequest.getConversationId())
                .isCancel(false)
                .build();

        return doExecuteRefund(request, paymentDetail, () ->
                Refund.createV2(apiRequest, options));
    }

    public Cancel executeCancel(CreateCancelRequest apiRequest, PaymentDetail paymentDetail) {
        RefundRequest request = RefundRequest.builder()
                .paymentId(apiRequest.getPaymentId())
                .amount(paymentDetail != null ? paymentDetail.getPaidPrice() : null)
                .currency(paymentDetail != null ? paymentDetail.getCurrency() : null)
                .ip(apiRequest.getIp())
                .reason(apiRequest.getReason())
                .description(apiRequest.getDescription())
                .conversationId(apiRequest.getConversationId())
                .isCancel(true)
                .build();

        return doExecuteCancel(request, paymentDetail, () ->
                Cancel.create(apiRequest, options));
    }

    private Refund doExecuteRefund(RefundRequest request, PaymentDetail paymentDetail,
                                    RefundApiCall<Refund> apiCall) {
        long startNs = System.nanoTime();
        metrics.recordRefundRequest(request);

        RefundContext context = getOrCreateContext(request, paymentDetail);

        try {
            balanceValidator.validateOrThrow(request, context);

            ArbitrationResult arbitration = arbitrator.arbitrate(request, context);
            metrics.recordArbitrationResult(arbitration);

            if (arbitration.isRejected()) {
                RefundException ex = new RefundException(
                        arbitration.getRejectErrorCode(),
                        arbitration.getRejectReason(),
                        request.getPaymentId(),
                        request.getPaymentTransactionId());
                metrics.recordRefundFailure(request, arbitration.getRejectErrorCode());
                throw ex;
            }

            if (arbitration.isQueued()) {
                return waitAndExecuteQueued(request, context, arbitration, apiCall, startNs);
            }

            return executeWithLock(request, context, apiCall, startNs);

        } catch (RefundException e) {
            metrics.recordRefundFailure(request, e.getErrorCode());
            if (e.isRetryable()) {
                submitCompensation(request, e.getErrorCode(), apiCall);
            }
            throw e;
        } catch (Exception e) {
            metrics.recordRefundFailure(request, RefundErrorCode.UNKNOWN_ERROR);
            submitCompensation(request, RefundErrorCode.UNKNOWN_ERROR, apiCall);
            throw RefundException.of(RefundErrorCode.UNKNOWN_ERROR, e.getMessage(), e);
        }
    }

    private Cancel doExecuteCancel(RefundRequest request, PaymentDetail paymentDetail,
                                    RefundApiCall<Cancel> apiCall) {
        long startNs = System.nanoTime();
        metrics.recordRefundRequest(request);

        RefundContext context = getOrCreateContext(request, paymentDetail);

        try {
            balanceValidator.validateOrThrow(request, context);

            ArbitrationResult arbitration = arbitrator.arbitrate(request, context);
            metrics.recordArbitrationResult(arbitration);

            if (arbitration.isRejected()) {
                RefundException ex = new RefundException(
                        arbitration.getRejectErrorCode(),
                        arbitration.getRejectReason(),
                        request.getPaymentId(),
                        request.getPaymentTransactionId());
                metrics.recordRefundFailure(request, arbitration.getRejectErrorCode());
                throw ex;
            }

            if (arbitration.isQueued()) {
                Refund refund = waitAndExecuteQueued(request, context, arbitration,
                        () -> {
                            Cancel c = apiCall.call();
                            Refund r = new Refund();
                            r.setPaymentId(c.getPaymentId());
                            r.setPrice(c.getPrice());
                            r.setCurrency(c.getCurrency());
                            r.setStatus(c.getStatus());
                            r.setErrorCode(c.getErrorCode());
                            r.setErrorMessage(c.getErrorMessage());
                            r.setErrorGroup(c.getErrorGroup());
                            r.setConversationId(c.getConversationId());
                            return r;
                        }, startNs);
                Cancel cancel = new Cancel();
                cancel.setPaymentId(refund.getPaymentId());
                cancel.setPrice(refund.getPrice());
                cancel.setCurrency(refund.getCurrency());
                cancel.setConnectorName(refund.getConnectorName());
                cancel.setAuthCode(refund.getAuthCode());
                cancel.setHostReference(refund.getHostReference());
                cancel.setStatus(refund.getStatus());
                cancel.setErrorCode(refund.getErrorCode());
                cancel.setErrorMessage(refund.getErrorMessage());
                cancel.setErrorGroup(refund.getErrorGroup());
                cancel.setLocale(refund.getLocale());
                cancel.setSystemTime(refund.getSystemTime());
                cancel.setConversationId(refund.getConversationId());
                return cancel;
            }

            return executeCancelWithLock(request, context, apiCall, startNs);

        } catch (RefundException e) {
            metrics.recordRefundFailure(request, e.getErrorCode());
            if (e.isRetryable()) {
                submitCancelCompensation(request, e.getErrorCode(), apiCall);
            }
            throw e;
        } catch (Exception e) {
            metrics.recordRefundFailure(request, RefundErrorCode.UNKNOWN_ERROR);
            submitCancelCompensation(request, RefundErrorCode.UNKNOWN_ERROR, apiCall);
            throw RefundException.of(RefundErrorCode.UNKNOWN_ERROR, e.getMessage(), e);
        }
    }

    private RefundContext getOrCreateContext(RefundRequest request, PaymentDetail paymentDetail) {
        String paymentId = request.getPaymentId() != null ? request.getPaymentId()
                : (paymentDetail != null ? String.valueOf(paymentDetail.getPaymentId()) : null);

        if (paymentId == null) {
            throw new RefundException(RefundErrorCode.INVALID_PAYMENT_ID,
                    "cannot determine paymentId");
        }

        return contextCache.computeIfAbsent(paymentId, pid -> {
            if (paymentDetail != null) {
                return new RefundContext(pid, paymentDetail);
            }
            return new RefundContext(pid, new PaymentDetail());
        });
    }

    private <T> T executeWithLock(RefundRequest request, RefundContext context,
                                   RefundApiCall<T> apiCall, long startNs) throws Exception {
        long lockStart = System.currentTimeMillis();
        try (RefundLockManager.LockHandle lock = lockManager.acquireLock(request, context)) {
            long lockWait = System.currentTimeMillis() - lockStart;
            metrics.recordLockAcquisition(lockWait);

            balanceValidator.validateOrThrow(request, context);

            T result = apiCall.call();

            long latencyNs = System.nanoTime() - startNs;
            metrics.recordRefundSuccess(request, latencyNs);

            return result;
        } catch (RefundException e) {
            if (e.getErrorCode().getCategory() == RefundErrorCode.ErrorCategory.CONCURRENCY) {
                metrics.recordLockContention();
                if (e.getErrorCode() == RefundErrorCode.REFUND_LOCK_TIMEOUT) {
                    metrics.recordLockTimeout();
                }
            }
            throw e;
        }
    }

    private Cancel executeCancelWithLock(RefundRequest request, RefundContext context,
                                          RefundApiCall<Cancel> apiCall, long startNs) throws Exception {
        long lockStart = System.currentTimeMillis();
        try (RefundLockManager.LockHandle lock = lockManager.acquireLock(request, context)) {
            long lockWait = System.currentTimeMillis() - lockStart;
            metrics.recordLockAcquisition(lockWait);

            balanceValidator.validateOrThrow(request, context);

            Cancel result = apiCall.call();
            context.setCancelled(true);

            long latencyNs = System.nanoTime() - startNs;
            metrics.recordRefundSuccess(request, latencyNs);

            return result;
        } catch (RefundException e) {
            if (e.getErrorCode().getCategory() == RefundErrorCode.ErrorCategory.CONCURRENCY) {
                metrics.recordLockContention();
                if (e.getErrorCode() == RefundErrorCode.REFUND_LOCK_TIMEOUT) {
                    metrics.recordLockTimeout();
                }
            }
            throw e;
        }
    }

    private Refund waitAndExecuteQueued(RefundRequest request, RefundContext context,
                                         ArbitrationResult arbitration,
                                         RefundApiCall<Refund> apiCall,
                                         long startNs) throws Exception {
        List<RefundRequest> ahead = arbitration.getAheadInQueue();
        long waitDeadline = System.currentTimeMillis() + request.getTimeoutMillis();

        while (System.currentTimeMillis() < waitDeadline) {
            boolean allDone = true;
            for (RefundRequest aheadReq : ahead) {
                if (context.getPendingRequests().contains(aheadReq)
                        && !aheadReq.isTimeout()) {
                    allDone = false;
                    break;
                }
            }
            if (allDone) {
                break;
            }
            Thread.sleep(50L);
        }

        return executeWithLock(request, context, apiCall, startNs);
    }

    private void submitCompensation(RefundRequest request, RefundErrorCode errorCode,
                                     RefundApiCall<Refund> apiCall) {
        metrics.recordCompensationCreated();
        compensationManager.submit(
                req -> {
                    Refund result = apiCall.call();
                    return result != null && "success".equalsIgnoreCase(result.getStatus());
                },
                request,
                errorCode
        );
    }

    private void submitCancelCompensation(RefundRequest request, RefundErrorCode errorCode,
                                           RefundApiCall<Cancel> apiCall) {
        metrics.recordCompensationCreated();
        compensationManager.submit(
                req -> {
                    Cancel result = apiCall.call();
                    return result != null && "success".equalsIgnoreCase(result.getStatus());
                },
                request,
                errorCode
        );
    }

    public RefundMetricsCollector.MetricsSnapshot getMetrics() {
        return metrics.snapshot();
    }

    public RefundContext getContext(String paymentId) {
        return contextCache.get(paymentId);
    }

    public CompensationManager getCompensationManager() {
        return compensationManager;
    }

    public RefundLockManager getLockManager() {
        return lockManager;
    }

    public void shutdown() {
        compensationManager.shutdown();
    }

    @FunctionalInterface
    public interface RefundApiCall<T> {
        T call() throws Exception;
    }
}
