package com.iyzipay.refund.error;

public class RefundException extends RuntimeException {

    private final RefundErrorCode errorCode;
    private final String detail;
    private final String paymentId;
    private final String paymentTransactionId;
    private final transient Object context;

    public RefundException(RefundErrorCode errorCode) {
        super(errorCode.getDescription());
        this.errorCode = errorCode;
        this.detail = null;
        this.paymentId = null;
        this.paymentTransactionId = null;
        this.context = null;
    }

    public RefundException(RefundErrorCode errorCode, String detail) {
        super(errorCode.getDescription() + ": " + detail);
        this.errorCode = errorCode;
        this.detail = detail;
        this.paymentId = null;
        this.paymentTransactionId = null;
        this.context = null;
    }

    public RefundException(RefundErrorCode errorCode, String detail, Throwable cause) {
        super(errorCode.getDescription() + ": " + detail, cause);
        this.errorCode = errorCode;
        this.detail = detail;
        this.paymentId = null;
        this.paymentTransactionId = null;
        this.context = null;
    }

    public RefundException(RefundErrorCode errorCode, String detail, String paymentId, String paymentTransactionId) {
        super(errorCode.getDescription() + ": " + detail);
        this.errorCode = errorCode;
        this.detail = detail;
        this.paymentId = paymentId;
        this.paymentTransactionId = paymentTransactionId;
        this.context = null;
    }

    public RefundException(RefundErrorCode errorCode, String detail, String paymentId,
                           String paymentTransactionId, Throwable cause) {
        super(errorCode.getDescription() + ": " + detail, cause);
        this.errorCode = errorCode;
        this.detail = detail;
        this.paymentId = paymentId;
        this.paymentTransactionId = paymentTransactionId;
        this.context = null;
    }

    public RefundException(RefundErrorCode errorCode, String detail, String paymentId,
                           String paymentTransactionId, Object context, Throwable cause) {
        super(errorCode.getDescription() + ": " + detail, cause);
        this.errorCode = errorCode;
        this.detail = detail;
        this.paymentId = paymentId;
        this.paymentTransactionId = paymentTransactionId;
        this.context = context;
    }

    public RefundErrorCode getErrorCode() {
        return errorCode;
    }

    public String getDetail() {
        return detail;
    }

    public String getPaymentId() {
        return paymentId;
    }

    public String getPaymentTransactionId() {
        return paymentTransactionId;
    }

    public Object getContext() {
        return context;
    }

    public boolean isRetryable() {
        return errorCode.isRetryable();
    }

    public static RefundException of(RefundErrorCode errorCode) {
        return new RefundException(errorCode);
    }

    public static RefundException of(RefundErrorCode errorCode, String detail) {
        return new RefundException(errorCode, detail);
    }

    public static RefundException of(RefundErrorCode errorCode, String detail, Throwable cause) {
        return new RefundException(errorCode, detail, cause);
    }
}
