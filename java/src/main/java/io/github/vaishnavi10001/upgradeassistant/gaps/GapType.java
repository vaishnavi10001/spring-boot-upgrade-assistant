package io.github.vaishnavi10001.upgradeassistant.gaps;

/** What happens to a dependency when the project moves to the target Spring Boot version. */
public enum GapType {
    /** The project sets no version, so it follows Spring Boot. */
    MOVES_WITH_BOOT,
    NO_CHANGE,
    /** The project sets the version, so it will not follow Spring Boot and needs a review. */
    SET_BY_PROJECT,
    /** The current Spring Boot version manages it, but the target does not. */
    NO_LONGER_MANAGED,
    /** The current version cannot be determined. */
    UNKNOWN
}
