package com.OrderPulse.Order.Exception;

import com.OrderPulse.Order.Enums.OrderStatus;

public class InvalidOrderTransitionException extends RuntimeException {

    public InvalidOrderTransitionException(OrderStatus from, OrderStatus to) {
        super("Cannot transition order from " + from + " to " + to);
    }

    public InvalidOrderTransitionException(String message) {
        super(message);
    }
}
