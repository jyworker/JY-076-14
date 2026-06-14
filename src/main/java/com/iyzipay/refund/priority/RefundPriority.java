package com.iyzipay.refund.priority;

public enum RefundPriority {

    FRAUD(100, "欺诈退款", true),
    BANK_CHARGEBACK(90, "银行拒付", true),
    CUSTOMER_COMPLAINT_HIGH(80, "高优先级客户投诉", true),
    REGULATORY(75, "监管强制退款", true),
    FULL_REFUND(70, "全额退款", false),
    MERCHANT_INITIATED(60, "商户发起退款", false),
    CUSTOMER_REQUEST(50, "客户主动请求", false),
    CUSTOMER_COMPLAINT_LOW(40, "低优先级客户投诉", false),
    PARTIAL_REFUND_STANDARD(30, "标准部分退款", false),
    LOW(10, "低优先级", false);

    private final int level;
    private final String description;
    private final boolean preemptive;

    RefundPriority(int level, String description, boolean preemptive) {
        this.level = level;
        this.description = description;
        this.preemptive = preemptive;
    }

    public int getLevel() {
        return level;
    }

    public String getDescription() {
        return description;
    }

    public boolean isPreemptive() {
        return preemptive;
    }

    public boolean higherThan(RefundPriority other) {
        return this.level > other.level;
    }

    public boolean lowerThan(RefundPriority other) {
        return this.level < other.level;
    }

    public static RefundPriority fromRefundReason(com.iyzipay.model.RefundReason reason) {
        if (reason == null) {
            return PARTIAL_REFUND_STANDARD;
        }
        switch (reason) {
            case FRAUD:
                return FRAUD;
            case BUYER_REQUEST:
                return CUSTOMER_REQUEST;
            case DOUBLE_PAYMENT:
                return MERCHANT_INITIATED;
            case OTHER:
            default:
                return PARTIAL_REFUND_STANDARD;
        }
    }
}
