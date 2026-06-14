package com.iyzipay.refund.priority;

import com.iyzipay.refund.model.RefundContext;
import com.iyzipay.refund.model.RefundRequest;

public interface PriorityStrategy {

    PriorityDecision evaluate(RefundRequest incoming, RefundContext context);

    enum DecisionType {
        ACCEPT,
        REJECT,
        QUEUE,
        PREEMPT_EXISTING
    }

    class PriorityDecision {
        private final DecisionType type;
        private final RefundPriority effectivePriority;
        private final String reason;
        private final RefundRequest preemptedRequest;

        private PriorityDecision(DecisionType type, RefundPriority effectivePriority,
                                 String reason, RefundRequest preemptedRequest) {
            this.type = type;
            this.effectivePriority = effectivePriority;
            this.reason = reason;
            this.preemptedRequest = preemptedRequest;
        }

        public static PriorityDecision accept(RefundPriority priority) {
            return new PriorityDecision(DecisionType.ACCEPT, priority, "accepted by priority", null);
        }

        public static PriorityDecision accept(RefundPriority priority, String reason) {
            return new PriorityDecision(DecisionType.ACCEPT, priority, reason, null);
        }

        public static PriorityDecision reject(String reason) {
            return new PriorityDecision(DecisionType.REJECT, null, reason, null);
        }

        public static PriorityDecision queue(RefundPriority priority, String reason) {
            return new PriorityDecision(DecisionType.QUEUE, priority, reason, null);
        }

        public static PriorityDecision preempt(RefundPriority priority, RefundRequest preempted, String reason) {
            return new PriorityDecision(DecisionType.PREEMPT_EXISTING, priority, reason, preempted);
        }

        public DecisionType getType() {
            return type;
        }

        public RefundPriority getEffectivePriority() {
            return effectivePriority;
        }

        public String getReason() {
            return reason;
        }

        public RefundRequest getPreemptedRequest() {
            return preemptedRequest;
        }

        public boolean isAccepted() {
            return type == DecisionType.ACCEPT || type == DecisionType.PREEMPT_EXISTING;
        }
    }
}
