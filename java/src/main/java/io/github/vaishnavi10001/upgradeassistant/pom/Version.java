package io.github.vaishnavi10001.upgradeassistant.pom;

/** A version that was either found in the project's files or could not be determined. */
public sealed interface Version {

    /** @param source where the version was found, for people to check */
    record Known(String value, String source) implements Version {
    }

    record Unknown(Reason reason, String detail) implements Version {
    }

    enum Reason {
        /** No version on the dependency or in any dependency management we can read. */
        NOT_DECLARED,
        PROPERTY_NOT_FOUND,
        PROPERTY_LOOP,
        /** Property references are too long or too many to follow safely. */
        TOO_COMPLEX,
        /** A range such as [1.0,2.0), or LATEST or RELEASE. */
        NOT_FIXED
    }
}
