package io.github.vaishnavi10001.upgradeassistant.pom;

/** A parent or imported POM that the project refers to but that we did not read. */
public record ExternalPom(String groupId, String artifactId, Version version, String whyNotRead) {
}
