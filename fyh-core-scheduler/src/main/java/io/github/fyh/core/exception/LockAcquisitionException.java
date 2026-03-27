package io.github.fyh.core.exception;

/**
 * Exception thrown when failed to acquire lock
 */
public class LockAcquisitionException extends SchedulerException {
    
    public LockAcquisitionException(String lockType) {
        super("Failed to acquire " + lockType + " lock");
    }
    
    public LockAcquisitionException(String lockType, Throwable cause) {
        super("Failed to acquire " + lockType + " lock", cause);
    }
}