package at.fhtw.ctfbackend.services;

/**
 * The host helper reported that the requested staging operation conflicts
 * with the current session (for example a deployment still in progress).
 */
public class StagingControlConflictException extends RuntimeException {

    public StagingControlConflictException() {
        super("Test environment is busy, try again shortly");
    }
}
