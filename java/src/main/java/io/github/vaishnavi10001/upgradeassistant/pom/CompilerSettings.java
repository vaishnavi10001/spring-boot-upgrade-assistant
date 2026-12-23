package io.github.vaishnavi10001.upgradeassistant.pom;

import java.util.Optional;

/**
 * Java versions set directly on the Maven compiler plugin, which win over properties.
 *
 * @param unclear true if the plugin is configured in a way we do not interpret
 */
public record CompilerSettings(Optional<Version> release, Optional<Version> source, boolean unclear) {
}
