package com.iyzipay.refund.model;

import com.iyzipay.model.RefundReason;
import com.iyzipay.refund.priority.RefundPriority;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public class RefundRequest {

    private final String requestId;
    private final String paymentId;
    private final String paymentTransactionId;
    private final BigDecimal amount;
    private final String currency;
    private final String ip;
    private final RefundReason reason;
    private final String description;
    private final RefundPriority priority;
    private final String conversationId;
    private final boolean isCancel;
    private final Instant createdAt;
    private final long timeoutMillis;

    private RefundRequest(Builder builder) {
        this.requestId = builder.requestId != null ? builder.requestId : UUID.randomUUID().toString();
        this.paymentId = builder.paymentId;
        this.paymentTransactionId = builder.paymentTransactionId;
        this.amount = builder.amount;
        this.currency = builder.currency;
        this.ip = builder.ip;
        this.reason = builder.reason;
        this.description = builder.description;
        this.priority = builder.priority != null ? builder.priority : resolvePriority(builder.reason);
        this.conversationId = builder.conversationId;
        this.isCancel = builder.isCancel;
        this.createdAt = builder.createdAt != null ? builder.createdAt : Instant.now();
        this.timeoutMillis = builder.timeoutMillis > 0 ? builder.timeoutMillis : 30000L;
    }

    private RefundPriority resolvePriority(RefundReason reason) {
        return RefundPriority.fromRefundReason(reason);
    }

    public String getRequestId() {
        return requestId;
    }

    public String getPaymentId() {
        return paymentId;
    }

    public String getPaymentTransactionId() {
        return paymentTransactionId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public String getIp() {
        return ip;
    }

    public RefundReason getReason() {
        return reason;
    }

    public String getDescription() {
        return description;
    }

    public RefundPriority getPriority() {
        return priority;
    }

    public String getConversationId() {
        return conversationId;
    }

    public boolean isCancel() {
        return isCancel;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public long getTimeoutMillis() {
        return timeoutMillis;
    }

    public boolean isTimeout() {
        return Instant.now().toEpochMilli() - createdAt.toEpochMilli() > timeoutMillis;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private String requestId;
        private String paymentId;
        private String paymentTransactionId;
        private BigDecimal amount;
        private String currency;
        private String ip;
        private RefundReason reason;
        private String description;
        private RefundPriority priority;
        private String conversationId;
        private boolean isCancel;
        private Instant createdAt;
        private long timeoutMillis;

        public Builder requestId(String requestId) {
            this.requestId = requestId;
            return this;
        }

        public Builder paymentId(String paymentId) {
            this.paymentId = paymentId;
            return this;
        }

        public Builder paymentTransactionId(String paymentTransactionId) {
            this.paymentTransactionId = paymentTransactionId;
            return this;
        }

        public Builder amount(BigDecimal amount) {
            this.amount = amount;
            return this;
        }

        public Builder currency(String currency) {
            this.currency = currency;
            return this;
        }

        public Builder ip(String ip) {
            this.ip = ip;
            return this;
        }

        public Builder reason(RefundReason reason) {
            this.reason = reason;
            return this;
        }

        public Builder description(String description) {
            this.description = description;
            return this;
        }

        public Builder priority(RefundPriority priority) {
            this.priority = priority;
            return this;
        }

        public Builder conversationId(String conversationId) {
            this.conversationId = conversationId;
            return this;
        }

        public Builder isCancel(boolean isCancel) {
            this.isCancel = isCancel;
            return this;
        }

        public Builder createdAt(Instant createdAt) {
            this.createdAt = createdAt;
            return this;
        }

        public Builder timeoutMillis(long timeoutMillis) {
            this.timeoutMillis = timeoutMillis;
            return this;
        }

        public RefundRequest build() {
            return new RefundRequest(this);
        }
    }
}
