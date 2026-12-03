package at.fhtw.ctfbackend.services;

/**
 * The host-local staging control endpoint could not be reached or returned a
 * response the backend would not forward. The message is intentionally safe
 * for the admin UI; raw host details stay in backend logs.
 */
public class StagingControlUnavailableException extends RuntimeException {

    public StagingControlUnavailableException() {
        super("Test environment control is unavailable");
    }
}
