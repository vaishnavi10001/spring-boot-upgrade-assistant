package io.github.vaishnavi10001.upgradeassistant.pom;

/** A dependency of the project. Classifier is empty when the POM does not set one. */
public record Dependency(String groupId, String artifactId, String type, String classifier, Version version) {
}
