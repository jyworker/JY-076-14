package com.iyzipay.refund;

import com.iyzipay.model.*;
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
import com.iyzipay.refund.priority.RefundPriority;
import com.iyzipay.refund.validation.RefundBalanceValidator;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class RefundOrchestratorTest {

    private RefundBalanceValidator validator;
    private DefaultPriorityStrategy priorityStrategy;
    private RefundConflictArbitrator arbitrator;
    private RefundLockManager lockManager;
    private CompensationManager compensationManager;
    private RefundMetricsCollector metrics;

    @Before
    public void setUp() {
        validator = new RefundBalanceValidator();
        priorityStrategy = new DefaultPriorityStrategy();
        arbitrator = new RefundConflictArbitrator(priorityStrategy);
        lockManager = new RefundLockManager();
        compensationManager = new CompensationManager();
        metrics = new RefundMetricsCollector();
        compensationManager.start();
    }

    @After
    public void tearDown() {
        compensationManager.shutdown();
    }

    private PaymentDetail createPaymentDetail(String paymentId, BigDecimal paidPrice) {
        PaymentDetail detail = new PaymentDetail();
        detail.setPaymentId(Long.valueOf(paymentId));
        detail.setPaidPrice(paidPrice);
        detail.setPrice(paidPrice);
        detail.setCurrency("TRY");
        detail.setCancels(new ArrayList<>());
        List<PaymentTxDetail> txList = new ArrayList<>();
        PaymentTxDetail tx = new PaymentTxDetail();
        tx.setPaymentTransactionId(1001L);
        tx.setPaidPrice(paidPrice);
        tx.setPrice(paidPrice);
        tx.setRefunds(new ArrayList<>());
        txList.add(tx);
        detail.setItemTransactions(txList);
        return detail;
    }

    @Test
    public void testErrorCode_categoriesAndRetryability() {
        assertTrue(RefundErrorCode.SUCCESS.isSuccess());
        assertTrue(RefundErrorCode.SUCCESS.getCategory() == RefundErrorCode.ErrorCategory.SUCCESS);

        assertFalse(RefundErrorCode.INVALID_REFUND_AMOUNT.isRetryable());
        assertEquals(RefundErrorCode.ErrorCategory.VALIDATION,
                RefundErrorCode.INVALID_REFUND_AMOUNT.getCategory());

        assertTrue(RefundErrorCode.REFUND_LOCK_TIMEOUT.isRetryable());
        assertEquals(RefundErrorCode.ErrorCategory.CONCURRENCY,
                RefundErrorCode.REFUND_LOCK_TIMEOUT.getCategory());

        assertTrue(RefundErrorCode.REFUND_GATEWAY_TIMEOUT.isRetryable());
        assertEquals(RefundErrorCode.ErrorCategory.EXTERNAL,
                RefundErrorCode.REFUND_GATEWAY_TIMEOUT.getCategory());

        assertTrue(RefundErrorCode.COMPENSATION_TASK_FAILED.isRetryable());
        assertEquals(RefundErrorCode.ErrorCategory.COMPENSATION,
                RefundErrorCode.COMPENSATION_TASK_FAILED.getCategory());
    }

    @Test
    public void testRefundPriority_hierarchy() {
        assertTrue(RefundPriority.FRAUD.higherThan(RefundPriority.CUSTOMER_REQUEST));
        assertTrue(RefundPriority.LOW.lowerThan(RefundPriority.FULL_REFUND));
        assertTrue(RefundPriority.FRAUD.isPreemptive());
        assertFalse(RefundPriority.CUSTOMER_REQUEST.isPreemptive());
    }

    @Test
    public void testRefundPriority_fromRefundReason() {
        assertEquals(RefundPriority.FRAUD, RefundPriority.fromRefundReason(RefundReason.FRAUD));
        assertEquals(RefundPriority.CUSTOMER_REQUEST, RefundPriority.fromRefundReason(RefundReason.BUYER_REQUEST));
        assertEquals(RefundPriority.MERCHANT_INITIATED, RefundPriority.fromRefundReason(RefundReason.DOUBLE_PAYMENT));
        assertEquals(RefundPriority.PARTIAL_REFUND_STANDARD, RefundPriority.fromRefundReason(RefundReason.OTHER));
        assertEquals(RefundPriority.PARTIAL_REFUND_STANDARD, RefundPriority.fromRefundReason(null));
    }

    @Test
    public void testBalanceValidator_validAmount() {
        PaymentDetail paymentDetail = createPaymentDetail("100", new BigDecimal("100.00"));
        RefundContext context = new RefundContext("100", paymentDetail);

        RefundRequest request = RefundRequest.builder()
                .paymentId("100")
                .paymentTransactionId("1001")
                .amount(new BigDecimal("50.00"))
                .currency("TRY")
                .priority(RefundPriority.CUSTOMER_REQUEST)
                .build();

        RefundBalanceValidator.ValidationResult result = validator.validate(request, context);
        assertTrue(result.isValid());
        assertTrue(result.getErrors().isEmpty());
    }

    @Test
    public void testBalanceValidator_insufficientBalance() {
        PaymentDetail paymentDetail = createPaymentDetail("101", new BigDecimal("50.00"));
        RefundContext context = new RefundContext("101", paymentDetail);

        RefundRequest request = RefundRequest.builder()
                .paymentId("101")
                .paymentTransactionId("1001")
                .amount(new BigDecimal("100.00"))
                .currency("TRY")
                .priority(RefundPriority.CUSTOMER_REQUEST)
                .build();

        RefundBalanceValidator.ValidationResult result = validator.validate(request, context);
        assertFalse(result.isValid());
        assertFalse(result.getErrors().isEmpty());
        assertEquals(RefundErrorCode.REFUND_AMOUNT_EXCEEDS_ITEM,
                result.getErrors().get(0).getErrorCode());
    }

    @Test
    public void testBalanceValidator_negativeAmount() {
        PaymentDetail paymentDetail = createPaymentDetail("102", new BigDecimal("100.00"));
        RefundContext context = new RefundContext("102", paymentDetail);

        RefundRequest request = RefundRequest.builder()
                .paymentId("102")
                .amount(new BigDecimal("-10.00"))
                .currency("TRY")
                .build();

        RefundBalanceValidator.ValidationResult result = validator.validate(request, context);
        assertFalse(result.isValid());
        assertEquals(RefundErrorCode.NEGATIVE_REFUND_AMOUNT,
                result.getErrors().get(0).getErrorCode());
    }

    @Test
    public void testBalanceValidator_zeroAmount() {
        PaymentDetail paymentDetail = createPaymentDetail("103", new BigDecimal("100.00"));
        RefundContext context = new RefundContext("103", paymentDetail);

        RefundRequest request = RefundRequest.builder()
                .paymentId("103")
                .amount(BigDecimal.ZERO)
                .currency("TRY")
                .build();

        RefundBalanceValidator.ValidationResult result = validator.validate(request, context);
        assertFalse(result.isValid());
        assertEquals(RefundErrorCode.ZERO_REFUND_AMOUNT,
                result.getErrors().get(0).getErrorCode());
    }

    @Test
    public void testBalanceValidator_currencyMismatch() {
        PaymentDetail paymentDetail = createPaymentDetail("104", new BigDecimal("100.00"));
        RefundContext context = new RefundContext("104", paymentDetail);

        RefundRequest request = RefundRequest.builder()
                .paymentId("104")
                .amount(new BigDecimal("10.00"))
                .currency("USD")
                .build();

        RefundBalanceValidator.ValidationResult result = validator.validate(request, context);
        assertFalse(result.isValid());
        assertEquals(RefundErrorCode.CURRENCY_MISMATCH,
                result.getErrors().get(0).getErrorCode());
    }

    @Test
    public void testBalanceValidator_alreadyCancelled() {
        PaymentDetail paymentDetail = createPaymentDetail("105", new BigDecimal("100.00"));
        RefundContext context = new RefundContext("105", paymentDetail);
        context.setCancelled(true);

        RefundRequest request = RefundRequest.builder()
                .paymentId("105")
                .amount(new BigDecimal("10.00"))
                .currency("TRY")
                .isCancel(false)
                .build();

        RefundBalanceValidator.ValidationResult result = validator.validate(request, context);
        assertFalse(result.isValid());
    }

    @Test
    public void testArbitrator_acceptsFirstRequest() {
        PaymentDetail paymentDetail = createPaymentDetail("200", new BigDecimal("100.00"));
        RefundContext context = new RefundContext("200", paymentDetail);

        RefundRequest request = RefundRequest.builder()
                .paymentId("200")
                .amount(new BigDecimal("30.00"))
                .currency("TRY")
                .priority(RefundPriority.CUSTOMER_REQUEST)
                .build();

        ArbitrationResult result = arbitrator.arbitrate(request, context);
        assertTrue(result.isSuccess());
        assertEquals(ArbitrationResult.Status.ACCEPTED, result.getStatus());
        assertTrue(context.getPendingRequests().contains(request));
    }

    @Test
    public void testArbitrator_preemptiveReplacesLowerPriority() {
        PaymentDetail paymentDetail = createPaymentDetail("201", new BigDecimal("100.00"));
        RefundContext context = new RefundContext("201", paymentDetail);

        RefundRequest lowPriority = RefundRequest.builder()
                .paymentId("201")
                .amount(new BigDecimal("30.00"))
                .currency("TRY")
                .priority(RefundPriority.LOW)
                .build();

        ArbitrationResult first = arbitrator.arbitrate(lowPriority, context);
        assertTrue(first.isSuccess());

        RefundRequest fraud = RefundRequest.builder()
                .paymentId("201")
                .amount(new BigDecimal("50.00"))
                .currency("TRY")
                .priority(RefundPriority.FRAUD)
                .build();

        ArbitrationResult second = arbitrator.arbitrate(fraud, context);
        assertEquals(ArbitrationResult.Status.PREEMPTED, second.getStatus());
        assertTrue(second.isSuccess());
        assertEquals(lowPriority.getRequestId(),
                second.getPreemptedRequest().getRequestId());
        assertTrue(context.getPendingRequests().contains(fraud));
    }

    @Test
    public void testArbitrator_queuesLowerPriority() {
        PaymentDetail paymentDetail = createPaymentDetail("202", new BigDecimal("100.00"));
        RefundContext context = new RefundContext("202", paymentDetail);

        RefundRequest high = RefundRequest.builder()
                .paymentId("202")
                .amount(new BigDecimal("30.00"))
                .currency("TRY")
                .priority(RefundPriority.FULL_REFUND)
                .build();

        arbitrator.arbitrate(high, context);
        context.setLockHolderRequestId(high.getRequestId());

        RefundRequest low = RefundRequest.builder()
                .paymentId("202")
                .amount(new BigDecimal("20.00"))
                .currency("TRY")
                .priority(RefundPriority.LOW)
                .build();

        ArbitrationResult result = arbitrator.arbitrate(low, context);
        assertEquals(ArbitrationResult.Status.QUEUED, result.getStatus());
        assertFalse(result.isQueued() == false);
        assertTrue(result.isQueued());
    }

    @Test
    public void testLockManager_acquireAndRelease() throws Exception {
        PaymentDetail paymentDetail = createPaymentDetail("300", new BigDecimal("100.00"));
        RefundContext context = new RefundContext("300", paymentDetail);

        RefundRequest request = RefundRequest.builder()
                .paymentId("300")
                .amount(new BigDecimal("10.00"))
                .currency("TRY")
                .build();

        try (RefundLockManager.LockHandle handle = lockManager.acquireLock(request, context)) {
            assertNotNull(handle);
            assertEquals("300", handle.getPaymentId());
            assertTrue(lockManager.isLocked("300"));
            assertEquals(request.getRequestId(), lockManager.getLockHolder("300"));
        }

        assertFalse(lockManager.isLocked("300"));
        assertNull(lockManager.getLockHolder("300"));
    }

    @Test
    public void testLockManager_concurrentAccess() throws Exception {
        PaymentDetail paymentDetail = createPaymentDetail("301", new BigDecimal("100.00"));
        RefundContext context = new RefundContext("301", paymentDetail);

        int threadCount = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch latch = new CountDownLatch(threadCount);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failCount = new AtomicInteger(0);

        for (int i = 0; i < threadCount; i++) {
            final int idx = i;
            executor.submit(() -> {
                try {
                    RefundRequest req = RefundRequest.builder()
                            .paymentId("301")
                            .amount(new BigDecimal("10.00"))
                            .currency("TRY")
                            .priority(idx < 3 ? RefundPriority.FRAUD : RefundPriority.LOW)
                            .timeoutMillis(1000L)
                            .build();

                    try (RefundLockManager.LockHandle handle = lockManager.acquireLock(req, context)) {
                        Thread.sleep(50L);
                        successCount.incrementAndGet();
                    }
                } catch (RefundException e) {
                    if (e.getErrorCode() == RefundErrorCode.REFUND_LOCK_TIMEOUT) {
                        failCount.incrementAndGet();
                    }
                } catch (Exception e) {
                    failCount.incrementAndGet();
                } finally {
                    latch.countDown();
                }
            });
        }

        assertTrue(latch.await(30, TimeUnit.SECONDS));
        executor.shutdown();

        assertTrue("expected some successes", successCount.get() > 0);
        assertEquals(threadCount, successCount.get() + failCount.get());
    }

    @Test
    public void testCompensationManager_retryAndSucceed() throws Exception {
        AtomicInteger attempts = new AtomicInteger(0);
        RefundRequest request = RefundRequest.builder()
                .paymentId("400")
                .amount(new BigDecimal("10.00"))
                .build();

        CompensationManager.CompensableAction action = req -> {
            int attempt = attempts.incrementAndGet();
            if (attempt < 3) {
                throw new RuntimeException("temporary failure");
            }
            return true;
        };

        CompensationManager localManager = new CompensationManager(3, 100L, null);
        localManager.start();

        try {
            CompensationManager.CompensationTask task = localManager.submit(
                    action, request, RefundErrorCode.REFUND_GATEWAY_ERROR);

            assertNotNull(task);
            assertEquals("400", task.getRequest().getPaymentId());

            long timeout = System.currentTimeMillis() + 10000L;
            while (!task.isDone() && System.currentTimeMillis() < timeout) {
                Thread.sleep(100L);
            }

            assertEquals(CompensationManager.CompensationStatus.COMPLETED, task.getStatus());
            assertEquals(3, task.getAttemptCount());
        } finally {
            localManager.shutdown();
        }
    }

    @Test
    public void testCompensationManager_retryExhausted() throws Exception {
        RefundRequest request = RefundRequest.builder()
                .paymentId("401")
                .amount(new BigDecimal("10.00"))
                .build();

        CompensationManager.CompensableAction action = req -> {
            throw new RuntimeException("always fail");
        };

        CompensationManager localManager = new CompensationManager(3, 100L, null);
        localManager.start();

        try {
            CompensationManager.CompensationTask task = localManager.submit(
                    action, request, RefundErrorCode.REFUND_GATEWAY_ERROR);

            long timeout = System.currentTimeMillis() + 15000L;
            while (!task.isDone() && System.currentTimeMillis() < timeout) {
                Thread.sleep(100L);
            }

            assertEquals(CompensationManager.CompensationStatus.FAILED, task.getStatus());
            assertEquals(3, task.getAttemptCount());
        } finally {
            localManager.shutdown();
        }
    }

    @Test
    public void testCompensationManager_cancelTask() {
        RefundRequest request = RefundRequest.builder()
                .paymentId("402")
                .amount(new BigDecimal("10.00"))
                .build();

        CompensationManager.CompensableAction action = req -> {
            Thread.sleep(10000L);
            return true;
        };

        CompensationManager.CompensationTask task = compensationManager.submit(
                action, request, RefundErrorCode.REFUND_GATEWAY_TIMEOUT);

        assertNotNull(task);
        assertTrue(compensationManager.cancelTask(task.getTaskId()));
        assertEquals(CompensationManager.CompensationStatus.CANCELLED, task.getStatus());
    }

    @Test
    public void testMetricsCollector_recordsRequests() {
        RefundRequest refundReq = RefundRequest.builder()
                .paymentId("500")
                .amount(new BigDecimal("10.00"))
                .priority(RefundPriority.CUSTOMER_REQUEST)
                .isCancel(false)
                .build();

        RefundRequest cancelReq = RefundRequest.builder()
                .paymentId("501")
                .amount(new BigDecimal("100.00"))
                .priority(RefundPriority.FULL_REFUND)
                .isCancel(true)
                .build();

        metrics.recordRefundRequest(refundReq);
        metrics.recordRefundRequest(cancelReq);
        metrics.recordRefundSuccess(refundReq, 50_000_000L);
        metrics.recordRefundFailure(cancelReq, RefundErrorCode.PAYMENT_ALREADY_CANCELLED);
        metrics.recordConflictDetected();
        metrics.recordLockAcquisition(100L);

        RefundMetricsCollector.MetricsSnapshot snapshot = metrics.snapshot();

        assertEquals(1L, snapshot.getTotalRefundRequests());
        assertEquals(1L, snapshot.getTotalCancelRequests());
        assertEquals(1L, snapshot.getSuccessfulRefunds());
        assertEquals(0L, snapshot.getSuccessfulCancels());
        assertEquals(0L, snapshot.getFailedRefunds());
        assertEquals(1L, snapshot.getFailedCancels());
        assertEquals(1L, snapshot.getConflictDetected());
        assertEquals(1L, snapshot.getLockAcquisitions());
        assertTrue(snapshot.getAvgRefundLatencyMs() > 0);
        assertEquals(1.0, snapshot.getRefundSuccessRate(), 0.001);
        assertEquals(0.0, snapshot.getCancelSuccessRate(), 0.001);
        assertTrue(snapshot.getErrorBreakdown().containsKey(RefundErrorCode.PAYMENT_ALREADY_CANCELLED));
        assertTrue(snapshot.getPriorityBreakdown().containsKey(RefundPriority.CUSTOMER_REQUEST));
    }

    @Test
    public void testRefundContext_calculatesRemaining() {
        PaymentDetail paymentDetail = createPaymentDetail("600", new BigDecimal("100.00"));
        List<RefundDetail> cancels = new ArrayList<>();
        RefundDetail rd1 = new RefundDetail();
        rd1.setRefundPrice(new BigDecimal("30.00"));
        cancels.add(rd1);
        RefundDetail rd2 = new RefundDetail();
        rd2.setRefundPrice(new BigDecimal("20.00"));
        cancels.add(rd2);
        paymentDetail.setCancels(cancels);

        RefundContext context = new RefundContext("600", paymentDetail);

        assertEquals(new BigDecimal("100.00"), context.getTotalPaidAmount());
        assertEquals(0, new BigDecimal("50.00").compareTo(context.getTotalRefundedAmount()));
        assertEquals(0, new BigDecimal("50.00").compareTo(context.getRemainingRefundableAmount()));
        assertFalse(context.isFullyRefunded());
    }

    @Test
    public void testRefundContext_fullyRefunded() {
        PaymentDetail paymentDetail = createPaymentDetail("601", new BigDecimal("50.00"));
        List<RefundDetail> cancels = new ArrayList<>();
        RefundDetail rd = new RefundDetail();
        rd.setRefundPrice(new BigDecimal("50.00"));
        cancels.add(rd);
        paymentDetail.setCancels(cancels);

        RefundContext context = new RefundContext("601", paymentDetail);
        assertTrue(context.isFullyRefunded());
        assertEquals(0, BigDecimal.ZERO.compareTo(context.getRemainingRefundableAmount()));
    }

    @Test
    public void testPriorityStrategy_evaluatesCorrectly() {
        PaymentDetail paymentDetail = createPaymentDetail("700", new BigDecimal("100.00"));
        RefundContext context = new RefundContext("700", paymentDetail);

        RefundRequest fraud = RefundRequest.builder()
                .paymentId("700")
                .priority(RefundPriority.FRAUD)
                .amount(new BigDecimal("50.00"))
                .build();

        PriorityStrategy.PriorityDecision decision1 = priorityStrategy.evaluate(fraud, context);
        assertTrue(decision1.isAccepted());

        context.addPendingRequest(fraud);
        context.setLockHolderRequestId(fraud.getRequestId());

        RefundRequest low = RefundRequest.builder()
                .paymentId("700")
                .priority(RefundPriority.LOW)
                .amount(new BigDecimal("10.00"))
                .build();

        PriorityStrategy.PriorityDecision decision2 = priorityStrategy.evaluate(low, context);
        assertEquals(PriorityStrategy.DecisionType.QUEUE, decision2.getType());

        RefundRequest chargeback = RefundRequest.builder()
                .paymentId("700")
                .priority(RefundPriority.BANK_CHARGEBACK)
                .amount(new BigDecimal("30.00"))
                .build();

        PriorityStrategy.PriorityDecision decision3 = priorityStrategy.evaluate(chargeback, context);
        assertEquals(PriorityStrategy.DecisionType.QUEUE, decision3.getType());
        assertNotNull(decision3.getEffectivePriority());
    }

    @Test
    public void testRefundException_carryContext() {
        RefundException ex = RefundException.of(
                RefundErrorCode.INSUFFICIENT_REFUNDABLE_BALANCE,
                "requested 100, remaining 50");

        assertEquals(RefundErrorCode.INSUFFICIENT_REFUNDABLE_BALANCE, ex.getErrorCode());
        assertTrue(ex.getMessage().contains("requested 100"));
        assertFalse(ex.isRetryable());

        RefundException retryable = RefundException.of(
                RefundErrorCode.REFUND_LOCK_TIMEOUT,
                "lock timeout");
        assertTrue(retryable.isRetryable());
    }
}
