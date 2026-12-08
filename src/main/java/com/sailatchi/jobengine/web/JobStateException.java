package com.sailatchi.jobengine.web;

/** The request conflicts with the job's current state, such as retrying a job that is not dead. */
public class JobStateException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public JobStateException(String message) {
        super(message);
    }
}
