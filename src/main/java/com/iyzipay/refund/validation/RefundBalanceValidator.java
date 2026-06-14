package com.iyzipay.refund.validation;

import com.iyzipay.model.Currency;
import com.iyzipay.refund.error.RefundErrorCode;
import com.iyzipay.refund.error.RefundException;
import com.iyzipay.refund.model.RefundContext;
import com.iyzipay.refund.model.RefundRequest;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public class RefundBalanceValidator {

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal EPSILON = new BigDecimal("0.0001");

    public ValidationResult validate(RefundRequest request, RefundContext context) {
        List<ValidationError> errors = new ArrayList<>();

        validateBasicParameters(request, errors);

        if (!errors.isEmpty()) {
            return ValidationResult.failed(errors);
        }

        validateCurrency(request, context, errors);
        validateAmountPositive(request, errors);

        if (!errors.isEmpty()) {
            return ValidationResult.failed(errors);
        }

        if (request.isCancel()) {
            validateCancelBalance(request, context, errors);
        } else {
            validateRefundBalance(request, context, errors);
        }

        return errors.isEmpty() ? ValidationResult.success() : ValidationResult.failed(errors);
    }

    private void validateBasicParameters(RefundRequest request, List<ValidationError> errors) {
        if (request == null) {
            errors.add(new ValidationError(RefundErrorCode.INVALID_REQUEST, "request is null"));
            return;
        }
        if (request.getPaymentId() == null || request.getPaymentId().trim().isEmpty()) {
            errors.add(new ValidationError(RefundErrorCode.INVALID_PAYMENT_ID, "paymentId is required"));
        }
        if (request.getAmount() == null) {
            errors.add(new ValidationError(RefundErrorCode.INVALID_REFUND_AMOUNT, "amount is required"));
        }
    }

    private void validateCurrency(RefundRequest request, RefundContext context, List<ValidationError> errors) {
        if (request.getCurrency() == null) {
            return;
        }
        try {
            Currency.valueOf(request.getCurrency());
        } catch (IllegalArgumentException e) {
            errors.add(new ValidationError(RefundErrorCode.CURRENCY_MISMATCH,
                    "unsupported currency: " + request.getCurrency()));
            return;
        }
        if (context != null && context.getPaymentDetail() != null
                && context.getPaymentDetail().getCurrency() != null) {
            if (!request.getCurrency().equals(context.getPaymentDetail().getCurrency())) {
                errors.add(new ValidationError(RefundErrorCode.CURRENCY_MISMATCH,
                        "request currency: " + request.getCurrency()
                                + " does not match payment currency: "
                                + context.getPaymentDetail().getCurrency()));
            }
        }
    }

    private void validateAmountPositive(RefundRequest request, List<ValidationError> errors) {
        BigDecimal amount = request.getAmount();
        if (amount.compareTo(ZERO) < 0) {
            errors.add(new ValidationError(RefundErrorCode.NEGATIVE_REFUND_AMOUNT,
                    "amount: " + amount));
        } else if (amount.compareTo(ZERO) == 0) {
            errors.add(new ValidationError(RefundErrorCode.ZERO_REFUND_AMOUNT,
                    "amount cannot be zero"));
        }
    }

    private void validateCancelBalance(RefundRequest request, RefundContext context,
                                       List<ValidationError> errors) {
        if (context == null) {
            errors.add(new ValidationError(RefundErrorCode.PAYMENT_NOT_FOUND,
                    "payment context not found for: " + request.getPaymentId()));
            return;
        }

        if (context.isCancelled()) {
            errors.add(new ValidationError(RefundErrorCode.PAYMENT_ALREADY_CANCELLED,
                    "payment: " + request.getPaymentId()));
            return;
        }

        BigDecimal remaining = context.getRemainingRefundableAmount();
        BigDecimal requested = request.getAmount();

        if (requested.compareTo(remaining) > 0) {
            errors.add(new ValidationError(RefundErrorCode.INSUFFICIENT_REFUNDABLE_BALANCE,
                    "requested: " + requested + ", remaining: " + remaining));
        }

        BigDecimal totalPaid = context.getTotalPaidAmount();
        if (requested.compareTo(totalPaid) > 0) {
            errors.add(new ValidationError(RefundErrorCode.REFUND_AMOUNT_EXCEEDS_PAID,
                    "requested: " + requested + ", total paid: " + totalPaid));
        }
    }

    private void validateRefundBalance(RefundRequest request, RefundContext context,
                                       List<ValidationError> errors) {
        if (context == null) {
            errors.add(new ValidationError(RefundErrorCode.PAYMENT_NOT_FOUND,
                    "payment context not found for: " + request.getPaymentId()));
            return;
        }

        if (context.isCancelled()) {
            errors.add(new ValidationError(RefundErrorCode.PAYMENT_ALREADY_CANCELLED,
                    "payment already cancelled: " + request.getPaymentId()));
            return;
        }

        if (context.isFullyRefunded()) {
            errors.add(new ValidationError(RefundErrorCode.INSUFFICIENT_REFUNDABLE_BALANCE,
                    "payment fully refunded"));
            return;
        }

        if (request.getPaymentTransactionId() != null) {
            validateTransactionLevelRefund(request, context, errors);
        } else {
            validatePaymentLevelRefund(request, context, errors);
        }
    }

    private void validateTransactionLevelRefund(RefundRequest request, RefundContext context,
                                                List<ValidationError> errors) {
        BigDecimal txRemaining = context.getRemainingRefundableForTransaction(request.getPaymentTransactionId());
        BigDecimal requested = request.getAmount();

        if (txRemaining.compareTo(ZERO) <= 0) {
            errors.add(new ValidationError(RefundErrorCode.PAYMENT_TRANSACTION_NOT_FOUND,
                    "no remaining balance for transaction: " + request.getPaymentTransactionId()));
            return;
        }

        if (requested.compareTo(txRemaining) > 0) {
            errors.add(new ValidationError(RefundErrorCode.REFUND_AMOUNT_EXCEEDS_ITEM,
                    "requested: " + requested + ", transaction remaining: " + txRemaining));
        }
    }

    private void validatePaymentLevelRefund(RefundRequest request, RefundContext context,
                                            List<ValidationError> errors) {
        BigDecimal remaining = context.getRemainingRefundableAmount();
        BigDecimal requested = request.getAmount();

        if (remaining.compareTo(ZERO) <= 0) {
            errors.add(new ValidationError(RefundErrorCode.INSUFFICIENT_REFUNDABLE_BALANCE,
                    "no remaining refundable balance"));
            return;
        }

        if (requested.compareTo(remaining) > 0) {
            errors.add(new ValidationError(RefundErrorCode.INSUFFICIENT_REFUNDABLE_BALANCE,
                    "requested: " + requested + ", remaining: " + remaining));
        }

        BigDecimal totalPaid = context.getTotalPaidAmount();
        BigDecimal totalRefunded = context.getTotalRefundedAmount();
        BigDecimal newTotal = totalRefunded.add(requested);

        if (newTotal.subtract(totalPaid).abs().compareTo(EPSILON) > 0
                && newTotal.compareTo(totalPaid) > 0) {
            errors.add(new ValidationError(RefundErrorCode.TOTAL_REFUND_EXCEEDS_LIMIT,
                    "requested + refunded: " + newTotal + ", total paid: " + totalPaid));
        }
    }

    public void validateOrThrow(RefundRequest request, RefundContext context) {
        ValidationResult result = validate(request, context);
        if (!result.isValid()) {
            ValidationError first = result.getErrors().get(0);
            throw new RefundException(first.getErrorCode(), first.getMessage(),
                    request.getPaymentId(), request.getPaymentTransactionId());
        }
    }

    public static class ValidationError {
        private final RefundErrorCode errorCode;
        private final String message;

        public ValidationError(RefundErrorCode errorCode, String message) {
            this.errorCode = errorCode;
            this.message = message;
        }

        public RefundErrorCode getErrorCode() {
            return errorCode;
        }

        public String getMessage() {
            return message;
        }
    }

    public static class ValidationResult {
        private final boolean valid;
        private final List<ValidationError> errors;

        private ValidationResult(boolean valid, List<ValidationError> errors) {
            this.valid = valid;
            this.errors = errors != null ? errors : new ArrayList<>();
        }

        public static ValidationResult success() {
            return new ValidationResult(true, null);
        }

        public static ValidationResult failed(List<ValidationError> errors) {
            return new ValidationResult(false, errors);
        }

        public boolean isValid() {
            return valid;
        }

        public List<ValidationError> getErrors() {
            return errors;
        }
    }
}
