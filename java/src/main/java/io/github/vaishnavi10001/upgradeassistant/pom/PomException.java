package io.github.vaishnavi10001.upgradeassistant.pom;

/** The project cannot be analysed. The message is written for the person running the tool. */
public class PomException extends RuntimeException {

    public PomException(String message) {
        super(message);
    }

    public PomException(String message, Throwable cause) {
        super(message, cause);
    }
}
