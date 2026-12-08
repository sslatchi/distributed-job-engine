package com.sailatchi.jobengine.core;

/** Does the actual work for one job type. Throwing means the attempt failed. */
public interface JobHandler {

    /** The job type this handler runs, such as {@code email.send}. */
    String type();

    /** Runs the job and returns a short result to store, or null. */
    String handle(Job job) throws Exception;
}
