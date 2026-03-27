package io.github.fyh.core.exception;

/**
 * Exception thrown when resource access fails
 */
public class ResourceAccessException extends SchedulerException {
    
    public ResourceAccessException(String message) {
        super("Resource access failed: " + message);
    }
    
    public ResourceAccessException(String message, Throwable cause) {
        super("Resource access failed: " + message, cause);
    }
}