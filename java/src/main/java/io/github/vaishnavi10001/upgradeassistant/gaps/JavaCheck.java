package io.github.vaishnavi10001.upgradeassistant.gaps;

import io.github.vaishnavi10001.upgradeassistant.pom.Version;

/** Whether the project's Java version is new enough for the target Spring Boot. */
public record JavaCheck(Version current, int minimum, Result result) {

    public enum Result {
        OK, TOO_OLD, UNKNOWN
    }
}
