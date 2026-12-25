package io.github.vaishnavi10001.upgradeassistant.gaps;

import io.github.vaishnavi10001.upgradeassistant.pom.Dependency;
import io.github.vaishnavi10001.upgradeassistant.pom.PomReport;
import io.github.vaishnavi10001.upgradeassistant.pom.ProjectReport;
import io.github.vaishnavi10001.upgradeassistant.pom.Version;
import io.github.vaishnavi10001.upgradeassistant.pom.Version.Known;
import io.github.vaishnavi10001.upgradeassistant.pom.Version.Reason;
import io.github.vaishnavi10001.upgradeassistant.pom.Version.Unknown;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/** Compares a project's dependencies with the versions the target Spring Boot release manages. */
@Component
public class GapReporter {

    public static final String TARGET_BOOT = "4.2.1";

    private final BootVersions target;

    GapReporter() {
        this.target = BootVersions.load(TARGET_BOOT).orElseThrow();
    }

    public ProjectGaps report(ProjectReport project) {
        return new ProjectGaps(
                project.poms().stream().map(pom -> new ProjectGaps.PomGaps(pom.file(), report(pom.report()))).toList(),
                project.notRead());
    }

    GapReport report(PomReport project) {
        Optional<CurrentBoot> found = CurrentBoot.find(project);
        Version bootVersion = found.map(CurrentBoot::version).orElse(
                new Unknown(Reason.NOT_DECLARED, "no Spring Boot parent or imported version list was found"));
        Optional<BootVersions> current = bootVersion instanceof Known known && known.value().startsWith("3.")
                ? BootVersions.load(known.value()) : Optional.empty();

        List<VersionGap> gaps = new ArrayList<>();
        List<Dependency> notManaged = new ArrayList<>();
        if (found.isPresent() && current.isPresent()) {
            for (Dependency dependency : project.dependencies()) {
                compare(dependency, project, found.get(), current.get())
                        .ifPresentOrElse(gaps::add, () -> notManaged.add(dependency));
            }
        }
        return new GapReport(
                bootVersion,
                TARGET_BOOT,
                current.isPresent() ? "" : problem(bootVersion),
                JavaChecker.check(project, found),
                List.copyOf(gaps),
                List.copyOf(notManaged),
                Stream.concat(project.missingParent().stream(), project.importedBoms().stream()).toList(),
                project.profilesNotApplied());
    }

    private static String problem(Version bootVersion) {
        return switch (bootVersion) {
            case Unknown unknown -> "The Spring Boot version is unknown: " + unknown.detail();
            case Known known when known.value().startsWith("3.") ->
                    "There is no saved version list for Spring Boot " + known.value();
            case Known known -> "This tool plans upgrades from Spring Boot 3, but the project uses " + known.value();
        };
    }

    /** Empty if neither Spring Boot version manages the dependency. */
    private Optional<VersionGap> compare(
            Dependency dependency, PomReport project, CurrentBoot boot, BootVersions currentVersions) {
        Optional<BootVersions.Managed> before = currentVersions.find(dependency);
        Optional<BootVersions.Managed> after = target.find(dependency);
        if (before.isEmpty() && after.isEmpty()) {
            return Optional.empty();
        }
        String targetVersion = after.map(BootVersions.Managed::version).orElse(null);

        if (dependency.version() instanceof Known) {
            return gap(dependency, dependency.version(), targetVersion, GapType.SET_BY_PROJECT, "");
        }
        Unknown unknown = (Unknown) dependency.version();
        if (unknown.reason() != Reason.NOT_DECLARED || before.isEmpty()) {
            return gap(dependency, unknown, targetVersion, GapType.UNKNOWN, unknown.detail());
        }

        BootVersions.Managed managed = before.get();
        Version override = boot.usesParent() ? project.properties().get(managed.property()) : null;
        if (override != null) {
            return gap(dependency, overriddenVersion(managed, override), targetVersion, GapType.SET_BY_PROJECT,
                    overrideNote(managed, after));
        }
        // An unread list can replace versions that Spring Boot itself imports. With a parent, the
        // versions Spring Boot sets directly are safe, because Maven prefers them over any import.
        boolean certain = boot.mayOverride().isEmpty() || (boot.usesParent() && managed.own());
        if (!certain) {
            String detail = "Spring Boot manages " + managed.version() + ", but "
                    + String.join(" or ", boot.mayOverride()) + " may change it and was not read";
            return gap(dependency, new Unknown(Reason.NOT_DECLARED, detail), targetVersion, GapType.UNKNOWN, detail);
        }
        GapType type = targetVersion == null ? GapType.NO_LONGER_MANAGED
                : targetVersion.equals(managed.version()) ? GapType.NO_CHANGE : GapType.MOVES_WITH_BOOT;
        return gap(dependency, new Known(managed.version(), "managed by the project's Spring Boot version"),
                targetVersion, type, "");
    }

    private static Version overriddenVersion(BootVersions.Managed managed, Version override) {
        // For an imported list, the property is the list's version, which can differ from the library's.
        return managed.own() ? override : new Unknown(Reason.NOT_DECLARED,
                "it comes from a version list that the project changes and that was not read");
    }

    private static String overrideNote(BootVersions.Managed before, Optional<BootVersions.Managed> after) {
        String note = "The project sets the Spring Boot property " + before.property() + ".";
        return after.isPresent() && !after.get().property().equals(before.property())
                ? note + " Spring Boot " + TARGET_BOOT + " does not use that property for this library."
                : note;
    }

    private static Optional<VersionGap> gap(
            Dependency d, Version current, String target, GapType type, String note) {
        return Optional.of(new VersionGap(
                d.groupId(), d.artifactId(), d.type(), d.classifier(), d.scope(), current, target, type, note));
    }
}
