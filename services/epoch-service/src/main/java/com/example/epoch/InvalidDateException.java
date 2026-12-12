package com.example.epoch;

/** The request's date is missing or not convertible; the message is safe to show to the client. */
class InvalidDateException extends RuntimeException {

    InvalidDateException(String message) {
        super(message);
    }
}
