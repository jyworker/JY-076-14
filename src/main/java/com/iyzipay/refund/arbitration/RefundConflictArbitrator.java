package com.iyzipay.refund.arbitration;

import com.iyzipay.refund.error.RefundErrorCode;
import com.iyzipay.refund.error.RefundException;
import com.iyzipay.refund.model.RefundContext;
import com.iyzipay.refund.model.RefundRequest;
import com.iyzipay.refund.priority.PriorityStrategy;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class RefundConflictArbitrator {

    private final PriorityStrategy priorityStrategy;
    private final ConflictListener conflictListener;

    public RefundConflictArbitrator(PriorityStrategy priorityStrategy) {
        this(priorityStrategy, null);
    }

    public RefundConflictArbitrator(PriorityStrategy priorityStrategy, ConflictListener conflictListener) {
        this.priorityStrategy = priorityStrategy;
        this.conflictListener = conflictListener;
    }

    public ArbitrationResult arbitrate(RefundRequest incoming, RefundContext context) {
        detectConflicts(incoming, context);

        PriorityStrategy.PriorityDecision decision = priorityStrategy.evaluate(incoming, context);

        List<RefundRequest> affected = new ArrayList<>();

        switch (decision.getType()) {
            case ACCEPT:
                return handleAccept(incoming, context, decision, affected);

            case REJECT:
                return handleReject(incoming, context, decision);

            case QUEUE:
                return handleQueue(incoming, context, decision, affected);

            case PREEMPT_EXISTING:
                return handlePreempt(incoming, context, decision, affected);

            default:
                throw new RefundException(RefundErrorCode.UNKNOWN_ERROR,
                        "unknown decision type: " + decision.getType());
        }
    }

    private void detectConflicts(RefundRequest incoming, RefundContext context) {
        List<ConflictType> conflicts = new ArrayList<>();

        if (context.isLocked()) {
            conflicts.add(ConflictType.CONCURRENT_LOCK);
        }

        if (context.isCancelled() && !incoming.isCancel()) {
            conflicts.add(ConflictType.CANCELLED_PAYMENT);
        }

        if (context.hasPendingRequests()) {
            for (RefundRequest pending : context.getPendingRequests()) {
                if (isOverlapping(incoming, pending)) {
                    conflicts.add(ConflictType.AMOUNT_OVERLAP);
                    break;
                }
            }
        }

        if (!conflicts.isEmpty() && conflictListener != null) {
            conflictListener.onConflictDetected(incoming, context, conflicts);
        }
    }

    private boolean isOverlapping(RefundRequest a, RefundRequest b) {
        if (a.isCancel() || b.isCancel()) {
            return true;
        }
        if (a.getPaymentTransactionId() != null && b.getPaymentTransactionId() != null) {
            return a.getPaymentTransactionId().equals(b.getPaymentTransactionId());
        }
        return a.getPaymentId().equals(b.getPaymentId());
    }

    private ArbitrationResult handleAccept(RefundRequest incoming, RefundContext context,
                                           PriorityStrategy.PriorityDecision decision,
                                           List<RefundRequest> affected) {
        context.addPendingRequest(incoming);
        notifyListener(incoming, context, decision, affected);
        return ArbitrationResult.accepted(incoming, decision.getEffectivePriority(), affected);
    }

    private ArbitrationResult handleReject(RefundRequest incoming, RefundContext context,
                                           PriorityStrategy.PriorityDecision decision) {
        notifyListener(incoming, context, decision, new ArrayList<>());
        return ArbitrationResult.rejected(incoming, decision.getReason(),
                RefundErrorCode.REFUND_REJECTED_BY_PRIORITY);
    }

    private ArbitrationResult handleQueue(RefundRequest incoming, RefundContext context,
                                          PriorityStrategy.PriorityDecision decision,
                                          List<RefundRequest> affected) {
        context.addPendingRequest(incoming);
        List<RefundRequest> ahead = getHigherPriorityPending(incoming, context);
        notifyListener(incoming, context, decision, ahead);
        return ArbitrationResult.queued(incoming, decision.getEffectivePriority(), ahead);
    }

    private ArbitrationResult handlePreempt(RefundRequest incoming, RefundContext context,
                                            PriorityStrategy.PriorityDecision decision,
                                            List<RefundRequest> affected) {
        RefundRequest preempted = decision.getPreemptedRequest();
        if (preempted != null) {
            context.removePendingRequest(preempted.getRequestId());
            affected.add(preempted);
        }
        context.addPendingRequest(incoming);
        notifyListener(incoming, context, decision, affected);
        return ArbitrationResult.preempted(incoming, decision.getEffectivePriority(), preempted, affected);
    }

    private List<RefundRequest> getHigherPriorityPending(RefundRequest incoming, RefundContext context) {
        List<RefundRequest> result = new ArrayList<>();
        for (RefundRequest pending : context.getPendingRequests()) {
            if (pending.getRequestId().equals(incoming.getRequestId())) {
                continue;
            }
            if (pending.getPriority().higherThan(incoming.getPriority())) {
                result.add(pending);
            }
        }
        result.sort(Comparator.comparingInt(r -> r.getPriority().getLevel()));
        return result;
    }

    private void notifyListener(RefundRequest incoming, RefundContext context,
                                PriorityStrategy.PriorityDecision decision,
                                List<RefundRequest> affected) {
        if (conflictListener != null) {
            conflictListener.onArbitrationComplete(incoming, context, decision, affected);
        }
    }

    public enum ConflictType {
        CONCURRENT_LOCK,
        CANCELLED_PAYMENT,
        AMOUNT_OVERLAP,
        FULLY_REFUNDED
    }

    public interface ConflictListener {
        void onConflictDetected(RefundRequest incoming, RefundContext context, List<ConflictType> conflicts);

        void onArbitrationComplete(RefundRequest incoming, RefundContext context,
                                   PriorityStrategy.PriorityDecision decision,
                                   List<RefundRequest> affectedRequests);
    }
}
