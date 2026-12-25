package io.github.vaishnavi10001.upgradeassistant.gaps;

import io.github.vaishnavi10001.upgradeassistant.pom.Version;

/**
 * @param target the version the target Spring Boot manages, or null if it does not manage this
 * @param note anything a person should know about this row, or empty
 */
public record VersionGap(String groupId, String artifactId, String type, String classifier,
        Version current, String target, GapType gap, String note) {
}
