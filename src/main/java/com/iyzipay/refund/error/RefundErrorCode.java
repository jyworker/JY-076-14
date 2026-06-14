package com.iyzipay.refund.error;

public enum RefundErrorCode {

    SUCCESS("0", "success", "成功", ErrorCategory.SUCCESS),

    INVALID_REQUEST("10001", "invalid_request", "请求参数无效", ErrorCategory.VALIDATION),
    INVALID_PAYMENT_ID("10002", "invalid_payment_id", "支付ID无效", ErrorCategory.VALIDATION),
    INVALID_PAYMENT_TRANSACTION_ID("10003", "invalid_payment_transaction_id", "支付交易ID无效", ErrorCategory.VALIDATION),
    INVALID_REFUND_AMOUNT("10004", "invalid_refund_amount", "退款金额无效", ErrorCategory.VALIDATION),
    INVALID_REFUND_REASON("10005", "invalid_refund_reason", "退款原因无效", ErrorCategory.VALIDATION),
    NEGATIVE_REFUND_AMOUNT("10006", "negative_refund_amount", "退款金额不能为负数", ErrorCategory.VALIDATION),
    ZERO_REFUND_AMOUNT("10007", "zero_refund_amount", "退款金额不能为零", ErrorCategory.VALIDATION),
    CURRENCY_MISMATCH("10008", "currency_mismatch", "币种不匹配", ErrorCategory.VALIDATION),

    PAYMENT_NOT_FOUND("20001", "payment_not_found", "支付记录不存在", ErrorCategory.BUSINESS),
    PAYMENT_NOT_REFUNDABLE("20002", "payment_not_refundable", "该支付不可退款", ErrorCategory.BUSINESS),
    PAYMENT_ALREADY_CANCELLED("20003", "payment_already_cancelled", "支付已被取消", ErrorCategory.BUSINESS),
    PAYMENT_STATUS_INVALID("20004", "payment_status_invalid", "支付状态无效，无法退款", ErrorCategory.BUSINESS),
    PAYMENT_TRANSACTION_NOT_FOUND("20005", "payment_transaction_not_found", "支付交易记录不存在", ErrorCategory.BUSINESS),

    INSUFFICIENT_REFUNDABLE_BALANCE("30001", "insufficient_refundable_balance", "可退款余额不足", ErrorCategory.BUSINESS),
    REFUND_AMOUNT_EXCEEDS_PAID("30002", "refund_amount_exceeds_paid", "退款金额超过实付金额", ErrorCategory.BUSINESS),
    REFUND_AMOUNT_EXCEEDS_ITEM("30003", "refund_amount_exceeds_item", "退款金额超过订单项实付金额", ErrorCategory.BUSINESS),
    TOTAL_REFUND_EXCEEDS_LIMIT("30004", "total_refund_exceeds_limit", "累计退款金额超过限制", ErrorCategory.BUSINESS),

    REFUND_CONFLICT_DETECTED("40001", "refund_conflict_detected", "检测到退款请求冲突", ErrorCategory.CONCURRENCY),
    REFUND_RACE_CONDITION("40002", "refund_race_condition", "退款并发竞争条件", ErrorCategory.CONCURRENCY),
    REFUND_LOCK_ACQUISITION_FAILED("40003", "refund_lock_acquisition_failed", "获取退款锁失败", ErrorCategory.CONCURRENCY),
    REFUND_LOCK_TIMEOUT("40004", "refund_lock_timeout", "退款锁超时", ErrorCategory.CONCURRENCY),
    REFUND_ALREADY_PROCESSING("40005", "refund_already_processing", "该支付正在处理退款中", ErrorCategory.CONCURRENCY),
    CONCURRENT_LIMIT_EXCEEDED("40006", "concurrent_limit_exceeded", "并发退款请求数超过限制", ErrorCategory.CONCURRENCY),

    REFUND_REJECTED_BY_PRIORITY("50001", "refund_rejected_by_priority", "退款因优先级被拒绝", ErrorCategory.STRATEGY),
    REFUND_QUEUE_FULL("50002", "refund_queue_full", "退款等待队列已满", ErrorCategory.STRATEGY),
    REFUND_PRIORITY_DEMOTED("50003", "refund_priority_demoted", "退款优先级被降级", ErrorCategory.STRATEGY),

    COMPENSATION_TASK_FAILED("60001", "compensation_task_failed", "补偿任务执行失败", ErrorCategory.COMPENSATION),
    COMPENSATION_TASK_RETRY_EXHAUSTED("60002", "compensation_task_retry_exhausted", "补偿任务重试次数耗尽", ErrorCategory.COMPENSATION),
    COMPENSATION_TASK_NOT_FOUND("60003", "compensation_task_not_found", "补偿任务不存在", ErrorCategory.COMPENSATION),
    COMPENSATION_TASK_ALREADY_COMPLETED("60004", "compensation_task_already_completed", "补偿任务已完成", ErrorCategory.COMPENSATION),

    REFUND_GATEWAY_ERROR("70001", "refund_gateway_error", "退款网关错误", ErrorCategory.EXTERNAL),
    REFUND_GATEWAY_TIMEOUT("70002", "refund_gateway_timeout", "退款网关超时", ErrorCategory.EXTERNAL),
    BANK_PROCESSING_ERROR("70003", "bank_processing_error", "银行处理错误", ErrorCategory.EXTERNAL),

    UNKNOWN_ERROR("99999", "unknown_error", "未知错误", ErrorCategory.SYSTEM);

    private final String code;
    private final String name;
    private final String description;
    private final ErrorCategory category;

    RefundErrorCode(String code, String name, String description, ErrorCategory category) {
        this.code = code;
        this.name = name;
        this.description = description;
        this.category = category;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public ErrorCategory getCategory() {
        return category;
    }

    public boolean isSuccess() {
        return this == SUCCESS;
    }

    public boolean isRetryable() {
        return category == ErrorCategory.CONCURRENCY
                || category == ErrorCategory.EXTERNAL
                || category == ErrorCategory.COMPENSATION;
    }

    public enum ErrorCategory {
        SUCCESS,
        VALIDATION,
        BUSINESS,
        CONCURRENCY,
        STRATEGY,
        COMPENSATION,
        EXTERNAL,
        SYSTEM
    }
}
