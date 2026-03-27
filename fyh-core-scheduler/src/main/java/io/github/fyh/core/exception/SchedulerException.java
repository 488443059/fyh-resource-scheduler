package io.github.fyh.core.exception;

/**
 * Base exception for scheduler operations
 */
public class SchedulerException extends RuntimeException {
    
    public SchedulerException(String message) {
        super(message);
    }
    
    public SchedulerException(String message, Throwable cause) {
        super(message, cause);
    }
}