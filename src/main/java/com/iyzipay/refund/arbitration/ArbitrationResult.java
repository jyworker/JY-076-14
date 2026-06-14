package com.iyzipay.refund.arbitration;

import com.iyzipay.refund.error.RefundErrorCode;
import com.iyzipay.refund.model.RefundRequest;
import com.iyzipay.refund.priority.RefundPriority;

import java.util.Collections;
import java.util.List;

public class ArbitrationResult {

    public enum Status {
        ACCEPTED,
        REJECTED,
        QUEUED,
        PREEMPTED
    }

    private final Status status;
    private final RefundRequest request;
    private final RefundPriority effectivePriority;
    private final String rejectReason;
    private final RefundErrorCode rejectErrorCode;
    private final List<RefundRequest> affectedRequests;
    private final List<RefundRequest> aheadInQueue;
    private final RefundRequest preemptedRequest;

    private ArbitrationResult(Status status, RefundRequest request, RefundPriority effectivePriority,
                              String rejectReason, RefundErrorCode rejectErrorCode,
                              List<RefundRequest> affectedRequests, List<RefundRequest> aheadInQueue,
                              RefundRequest preemptedRequest) {
        this.status = status;
        this.request = request;
        this.effectivePriority = effectivePriority;
        this.rejectReason = rejectReason;
        this.rejectErrorCode = rejectErrorCode;
        this.affectedRequests = affectedRequests != null ? Collections.unmodifiableList(affectedRequests)
                : Collections.emptyList();
        this.aheadInQueue = aheadInQueue != null ? Collections.unmodifiableList(aheadInQueue)
                : Collections.emptyList();
        this.preemptedRequest = preemptedRequest;
    }

    public static ArbitrationResult accepted(RefundRequest request, RefundPriority priority,
                                             List<RefundRequest> affected) {
        return new ArbitrationResult(Status.ACCEPTED, request, priority, null, null,
                affected, null, null);
    }

    public static ArbitrationResult rejected(RefundRequest request, String reason, RefundErrorCode code) {
        return new ArbitrationResult(Status.REJECTED, request, null, reason, code,
                null, null, null);
    }

    public static ArbitrationResult queued(RefundRequest request, RefundPriority priority,
                                           List<RefundRequest> ahead) {
        return new ArbitrationResult(Status.QUEUED, request, priority, null, null,
                null, ahead, null);
    }

    public static ArbitrationResult preempted(RefundRequest request, RefundPriority priority,
                                              RefundRequest preempted, List<RefundRequest> affected) {
        return new ArbitrationResult(Status.PREEMPTED, request, priority, null, null,
                affected, null, preempted);
    }

    public Status getStatus() {
        return status;
    }

    public RefundRequest getRequest() {
        return request;
    }

    public RefundPriority getEffectivePriority() {
        return effectivePriority;
    }

    public String getRejectReason() {
        return rejectReason;
    }

    public RefundErrorCode getRejectErrorCode() {
        return rejectErrorCode;
    }

    public List<RefundRequest> getAffectedRequests() {
        return affectedRequests;
    }

    public List<RefundRequest> getAheadInQueue() {
        return aheadInQueue;
    }

    public RefundRequest getPreemptedRequest() {
        return preemptedRequest;
    }

    public boolean isSuccess() {
        return status == Status.ACCEPTED || status == Status.PREEMPTED;
    }

    public boolean isQueued() {
        return status == Status.QUEUED;
    }

    public boolean isRejected() {
        return status == Status.REJECTED;
    }
}
