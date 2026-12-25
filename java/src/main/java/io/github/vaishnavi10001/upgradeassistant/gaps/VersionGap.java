package io.github.vaishnavi10001.upgradeassistant.gaps;

import io.github.vaishnavi10001.upgradeassistant.pom.Version;

/**
 * @param scope empty when not set, which normally means compile
 * @param target the version the target Spring Boot manages, or null if it does not manage this
 * @param note anything a person should know about this row, or empty
 */
public record VersionGap(String groupId, String artifactId, String type, String classifier, String scope,
        Version current, String target, GapType gap, String note) {
}
