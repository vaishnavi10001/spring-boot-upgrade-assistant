package io.github.vaishnavi10001.upgradeassistant.pom;

import java.util.List;
import java.util.Map;

/** One POM exactly as written, before properties and parents are applied. Missing values are null. */
record RawPom(
        String groupId,
        String artifactId,
        String version,
        Parent parent,
        Map<String, String> properties,
        List<Entry> dependencies,
        List<Entry> managedDependencies,
        List<String> modules,
        List<String> profiles) {

    /** @param relativePath null when absent, empty when the POM says not to look locally */
    record Parent(String groupId, String artifactId, String version, String relativePath) {
    }

    record Entry(String groupId, String artifactId, String version, String type, String classifier, String scope) {
    }

    String effectiveGroupId() {
        return groupId == null && parent != null ? parent.groupId() : groupId;
    }

    String effectiveVersion() {
        return version == null && parent != null ? parent.version() : version;
    }
}
