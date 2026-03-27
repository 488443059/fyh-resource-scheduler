package io.github.fyh.core.exception;

/**
 * Exception thrown when index operation fails
 */
public class IndexOperationException extends SchedulerException {
    
    public IndexOperationException(String operation, String message) {
        super("Index " + operation + " failed: " + message);
    }
    
    public IndexOperationException(String operation, Throwable cause) {
        super("Index " + operation + " failed", cause);
    }
}