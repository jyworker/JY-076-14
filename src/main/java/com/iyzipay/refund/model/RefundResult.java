package com.iyzipay.refund.model;

import com.iyzipay.refund.error.RefundErrorCode;
import com.iyzipay.refund.error.RefundException;

public class RefundResult<T> {

    private final boolean success;
    private final T data;
    private final RefundErrorCode errorCode;
    private final String errorMessage;
    private final String errorGroup;
    private final boolean queued;
    private final String compensationTaskId;
    private final long processingTimeMs;

    private RefundResult(boolean success, T data, RefundErrorCode errorCode,
                          String errorMessage, String errorGroup, boolean queued,
                          String compensationTaskId, long processingTimeMs) {
        this.success = success;
        this.data = data;
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
        this.errorGroup = errorGroup;
        this.queued = queued;
        this.compensationTaskId = compensationTaskId;
        this.processingTimeMs = processingTimeMs;
    }

    public static <T> RefundResult<T> success(T data) {
        return new RefundResult<>(true, data, RefundErrorCode.SUCCESS,
                null, null, false, null, 0);
    }

    public static <T> RefundResult<T> success(T data, long processingTimeMs) {
        return new RefundResult<>(true, data, RefundErrorCode.SUCCESS,
                null, null, false, null, processingTimeMs);
    }

    public static <T> RefundResult<T> queued(T data, long processingTimeMs) {
        return new RefundResult<>(true, data, RefundErrorCode.SUCCESS,
                null, null, true, null, processingTimeMs);
    }

    public static <T> RefundResult<T> failure(RefundException exception) {
        return new RefundResult<>(false, null, exception.getErrorCode(),
                exception.getMessage(),
                exception.getErrorCode().getCategory().name(),
                false, null, 0);
    }

    public static <T> RefundResult<T> failure(RefundException exception, String compensationTaskId) {
        return new RefundResult<>(false, null, exception.getErrorCode(),
                exception.getMessage(),
                exception.getErrorCode().getCategory().name(),
                false, compensationTaskId, 0);
    }

    public static <T> RefundResult<T> failure(RefundErrorCode errorCode, String message) {
        return new RefundResult<>(false, null, errorCode, message,
                errorCode.getCategory().name(), false, null, 0);
    }

    public boolean isSuccess() {
        return success;
    }

    public T getData() {
        return data;
    }

    public RefundErrorCode getErrorCode() {
        return errorCode;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public String getErrorGroup() {
        return errorGroup;
    }

    public boolean isQueued() {
        return queued;
    }

    public String getCompensationTaskId() {
        return compensationTaskId;
    }

    public long getProcessingTimeMs() {
        return processingTimeMs;
    }

    public boolean hasCompensation() {
        return compensationTaskId != null;
    }

    public String getFormattedErrorCode() {
        return errorCode != null ? errorCode.getCode() : null;
    }

    public String getFormattedErrorName() {
        return errorCode != null ? errorCode.getName() : null;
    }
}
