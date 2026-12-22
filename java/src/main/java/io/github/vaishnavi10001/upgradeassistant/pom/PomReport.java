package io.github.vaishnavi10001.upgradeassistant.pom;

import java.util.List;
import java.util.Optional;

/**
 * What could be learned from a project's root POM and its local parents.
 *
 * @param missingParent the first parent that is not in the project, if any
 * @param importedBoms version lists the project imports, which are never read
 * @param modulesNotAnalysed submodules named in the root POM
 * @param profilesNotApplied profiles that could change these results in a real build
 */
public record PomReport(
        String groupId,
        String artifactId,
        Version version,
        List<Dependency> dependencies,
        Optional<ExternalPom> missingParent,
        List<ExternalPom> importedBoms,
        List<String> modulesNotAnalysed,
        List<String> profilesNotApplied) {
}
