package sg.edu.nus.iss.se24_2ft.unit1.ca.service;

/**
 * Immutable outcome returned by the checkout application service.
 */
public final class CheckoutResult {

    public enum Status {
        SUCCESS,
        INVALID_INPUT,
        NOT_FOUND,
        INSUFFICIENT_STOCK,
        INSUFFICIENT_POINTS,
        VERSION_CONFLICT,
        DATA_INCOMPLETE,
        UNAVAILABLE,
        OUTCOME_UNKNOWN
    }

    private final Status status;
    private final Long saleId;
    private final String message;

    private CheckoutResult(Status status, Long saleId, String message) {
        if (status == null) {
            throw new IllegalArgumentException("Checkout status is required.");
        }
        this.status = status;
        this.saleId = saleId;
        this.message = message == null ? "" : message;
    }

    public static CheckoutResult success(long saleId) {
        if (saleId <= 0) {
            throw new IllegalArgumentException("Sale ID must be positive.");
        }
        return new CheckoutResult(Status.SUCCESS, saleId, "Checkout completed.");
    }

    public static CheckoutResult failure(Status status, String message) {
        if (status == Status.SUCCESS) {
            throw new IllegalArgumentException("Use success() for successful checkout.");
        }
        return new CheckoutResult(status, null, message);
    }

    public Status getStatus() {
        return status;
    }

    public Long getSaleId() {
        return saleId;
    }

    public String getMessage() {
        return message;
    }

    public boolean isSuccessful() {
        return status == Status.SUCCESS;
    }
}
