package com.iyzipay.refund.model;

import com.iyzipay.model.PaymentDetail;
import com.iyzipay.model.PaymentTxDetail;
import com.iyzipay.model.RefundDetail;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class RefundContext {

    private final String paymentId;
    private final PaymentDetail paymentDetail;
    private final BigDecimal totalPaidAmount;
    private final BigDecimal totalRefundedAmount;
    private final List<RefundDetail> refundHistory;
    private final List<PaymentTxDetail> transactionDetails;
    private final List<RefundRequest> pendingRequests;
    private volatile boolean cancelled;
    private volatile String lockHolderRequestId;
    private volatile long lockAcquiredAt;

    public RefundContext(String paymentId, PaymentDetail paymentDetail) {
        this.paymentId = paymentId;
        this.paymentDetail = paymentDetail;
        this.totalPaidAmount = paymentDetail != null ? paymentDetail.getPaidPrice() : BigDecimal.ZERO;
        this.refundHistory = paymentDetail != null && paymentDetail.getCancels() != null
                ? paymentDetail.getCancels() : new ArrayList<>();
        this.totalRefundedAmount = calculateTotalRefunded();
        this.transactionDetails = paymentDetail != null && paymentDetail.getItemTransactions() != null
                ? paymentDetail.getItemTransactions() : new ArrayList<>();
        this.pendingRequests = new CopyOnWriteArrayList<>();
        this.cancelled = false;
    }

    private BigDecimal calculateTotalRefunded() {
        return refundHistory.stream()
                .map(RefundDetail::getRefundPrice)
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal getRemainingRefundableAmount() {
        BigDecimal remaining = totalPaidAmount.subtract(totalRefundedAmount);
        return remaining.max(BigDecimal.ZERO);
    }

    public BigDecimal getRemainingRefundableForTransaction(String paymentTransactionId) {
        PaymentTxDetail tx = findTransaction(paymentTransactionId);
        if (tx == null) {
            return BigDecimal.ZERO;
        }
        BigDecimal txPaid = tx.getPaidPrice() != null ? tx.getPaidPrice() : BigDecimal.ZERO;
        BigDecimal txRefunded = calculateTxRefunded(tx);
        return txPaid.subtract(txRefunded).max(BigDecimal.ZERO);
    }

    private BigDecimal calculateTxRefunded(PaymentTxDetail tx) {
        if (tx.getRefunds() == null) {
            return BigDecimal.ZERO;
        }
        return tx.getRefunds().stream()
                .map(r -> {
                    try {
                        java.lang.reflect.Method m = r.getClass().getMethod("getRefundPrice");
                        return (BigDecimal) m.invoke(r);
                    } catch (Exception e) {
                        return BigDecimal.ZERO;
                    }
                })
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private PaymentTxDetail findTransaction(String paymentTransactionId) {
        if (paymentTransactionId == null) {
            return null;
        }
        for (PaymentTxDetail tx : transactionDetails) {
            if (paymentTransactionId.equals(String.valueOf(tx.getPaymentTransactionId()))) {
                return tx;
            }
        }
        return null;
    }

    public boolean isFullyRefunded() {
        return getRemainingRefundableAmount().compareTo(BigDecimal.ZERO) <= 0;
    }

    public String getPaymentId() {
        return paymentId;
    }

    public PaymentDetail getPaymentDetail() {
        return paymentDetail;
    }

    public BigDecimal getTotalPaidAmount() {
        return totalPaidAmount;
    }

    public BigDecimal getTotalRefundedAmount() {
        return totalRefundedAmount;
    }

    public List<RefundDetail> getRefundHistory() {
        return refundHistory;
    }

    public List<PaymentTxDetail> getTransactionDetails() {
        return transactionDetails;
    }

    public List<RefundRequest> getPendingRequests() {
        return pendingRequests;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }

    public String getLockHolderRequestId() {
        return lockHolderRequestId;
    }

    public void setLockHolderRequestId(String lockHolderRequestId) {
        this.lockHolderRequestId = lockHolderRequestId;
    }

    public long getLockAcquiredAt() {
        return lockAcquiredAt;
    }

    public void setLockAcquiredAt(long lockAcquiredAt) {
        this.lockAcquiredAt = lockAcquiredAt;
    }

    public boolean isLocked() {
        return lockHolderRequestId != null;
    }

    public void addPendingRequest(RefundRequest request) {
        pendingRequests.add(request);
    }

    public void removePendingRequest(String requestId) {
        pendingRequests.removeIf(r -> requestId.equals(r.getRequestId()));
    }

    public boolean hasPendingRequests() {
        return !pendingRequests.isEmpty();
    }
}
