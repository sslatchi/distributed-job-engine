package com.sailatchi.jobengine.core;

/** Thrown by a handler when retrying cannot help, such as a malformed payload. The job goes straight to DEAD. */
public class NonRetryableJobException extends Exception {

    private static final long serialVersionUID = 1L;

    public NonRetryableJobException(String message) {
        super(message);
    }

    public NonRetryableJobException(String message, Throwable cause) {
        super(message, cause);
    }
}
