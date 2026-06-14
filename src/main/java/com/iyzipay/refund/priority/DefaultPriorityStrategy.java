package com.iyzipay.refund.priority;

import com.iyzipay.refund.error.RefundErrorCode;
import com.iyzipay.refund.error.RefundException;
import com.iyzipay.refund.model.RefundContext;
import com.iyzipay.refund.model.RefundRequest;

import java.util.Comparator;
import java.util.List;

public class DefaultPriorityStrategy implements PriorityStrategy {

    private static final int MAX_QUEUE_SIZE = 100;
    private static final int MAX_PENDING_PER_PAYMENT = 5;

    @Override
    public PriorityDecision evaluate(RefundRequest incoming, RefundContext context) {
        if (incoming == null) {
            throw new RefundException(RefundErrorCode.INVALID_REQUEST, "refund request is null");
        }

        RefundPriority incomingPriority = incoming.getPriority();

        if (context.isCancelled()) {
            return PriorityDecision.reject("payment already cancelled");
        }

        if (context.isFullyRefunded()) {
            return PriorityDecision.reject("payment fully refunded");
        }

        if (incomingPriority.isPreemptive()) {
            return handlePreemptive(incoming, context, incomingPriority);
        }

        return handleNormalPriority(incoming, context, incomingPriority);
    }

    private PriorityDecision handlePreemptive(RefundRequest incoming, RefundContext context,
                                              RefundPriority priority) {
        List<RefundRequest> pending = context.getPendingRequests();

        if (pending.isEmpty() && !context.isLocked()) {
            return PriorityDecision.accept(priority, "preemptive request accepted immediately");
        }

        RefundRequest lowestPending = pending.stream()
                .min(Comparator.comparingInt(r -> r.getPriority().getLevel()))
                .orElse(null);

        if (lowestPending != null && priority.higherThan(lowestPending.getPriority())) {
            if (context.isLocked()
                    && !priority.higherThan(findLockHolderPriority(context))) {
                return PriorityDecision.queue(priority, "preemptive queued - lock held by equal/higher priority");
            }
            return PriorityDecision.preempt(priority, lowestPending,
                    "preemptive request replaces lower priority pending request");
        }

        if (pending.size() < MAX_PENDING_PER_PAYMENT) {
            return PriorityDecision.queue(priority, "preemptive request queued");
        }

        return PriorityDecision.reject("max pending requests reached for preemptive");
    }

    private PriorityDecision handleNormalPriority(RefundRequest incoming, RefundContext context,
                                                  RefundPriority priority) {
        List<RefundRequest> pending = context.getPendingRequests();

        if (pending.isEmpty() && !context.isLocked()) {
            return PriorityDecision.accept(priority);
        }

        RefundRequest highestPending = pending.stream()
                .max(Comparator.comparingInt(r -> r.getPriority().getLevel()))
                .orElse(null);

        if (highestPending != null && priority.lowerThan(highestPending.getPriority())) {
            if (pending.size() >= MAX_QUEUE_SIZE) {
                return PriorityDecision.reject("refund queue full");
            }
            if (pending.size() >= MAX_PENDING_PER_PAYMENT) {
                return PriorityDecision.reject("max pending requests per payment reached");
            }
            return PriorityDecision.queue(priority, "queued behind higher priority requests");
        }

        if (context.isLocked()) {
            if (pending.size() >= MAX_PENDING_PER_PAYMENT) {
                return PriorityDecision.reject("max pending requests per payment reached");
            }
            return PriorityDecision.queue(priority, "queued - another refund in progress");
        }

        return PriorityDecision.accept(priority);
    }

    private RefundPriority findLockHolderPriority(RefundContext context) {
        String holderId = context.getLockHolderRequestId();
        if (holderId == null) {
            return RefundPriority.LOW;
        }
        return context.getPendingRequests().stream()
                .filter(r -> holderId.equals(r.getRequestId()))
                .map(RefundRequest::getPriority)
                .findFirst()
                .orElse(RefundPriority.PARTIAL_REFUND_STANDARD);
    }
}
