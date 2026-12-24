package com.OrderPulse.Dispatch.Exception;

public class OfferConflictException extends RuntimeException {

    private final String code;

    public OfferConflictException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
