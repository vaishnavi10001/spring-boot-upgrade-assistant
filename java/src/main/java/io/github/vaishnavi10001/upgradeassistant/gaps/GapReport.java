package io.github.vaishnavi10001.upgradeassistant.gaps;

import io.github.vaishnavi10001.upgradeassistant.pom.Dependency;
import io.github.vaishnavi10001.upgradeassistant.pom.ExternalPom;
import io.github.vaishnavi10001.upgradeassistant.pom.Version;
import java.util.List;

/**
 * @param problem why the dependencies could not be compared, or empty if they were
 * @param gaps dependencies managed by the current or target Spring Boot version
 * @param notManagedByBoot dependencies that neither version manages
 * @param notRead parents and version lists that could affect the project but were not read
 */
public record GapReport(
        Version currentBoot,
        String targetBoot,
        String problem,
        JavaCheck java,
        List<VersionGap> gaps,
        List<Dependency> notManagedByBoot,
        List<ExternalPom> notRead,
        List<String> modulesNotAnalysed,
        List<String> profilesNotApplied) {
}
