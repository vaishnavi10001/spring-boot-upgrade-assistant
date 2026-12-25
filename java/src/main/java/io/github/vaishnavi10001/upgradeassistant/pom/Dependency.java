package io.github.vaishnavi10001.upgradeassistant.pom;

/**
 * A dependency of the project.
 *
 * @param classifier empty when the POM does not set one
 * @param scope empty when no POM we read sets one, which normally means compile
 */
public record Dependency(String groupId, String artifactId, String type, String classifier, String scope,
        Version version) {
}
