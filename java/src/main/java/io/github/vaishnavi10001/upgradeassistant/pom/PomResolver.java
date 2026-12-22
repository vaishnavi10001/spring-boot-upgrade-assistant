package io.github.vaishnavi10001.upgradeassistant.pom;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Works out dependency versions from a project's root POM and the parents stored beside it.
 * Only reads files: it never runs Maven and never uses the network.
 */
@Component
public class PomResolver {

    private final PomReader reader;

    PomResolver(PomReader reader) {
        this.reader = reader;
    }

    public PomReport resolve(Path projectFolder) {
        ProjectFiles files = new ProjectFiles(projectFolder);
        Path rootPom = files.findPom(files.root(), "pom.xml").orElseThrow(
                () -> new PomException("No pom.xml inside the project folder: " + projectFolder));

        Lineage lineage = readLineage(files, rootPom);
        RawPom root = lineage.poms().getFirst().pom();
        PropertyResolver properties = new PropertyResolver(mergeProperties(lineage.poms()));

        Map<Key, Version> managed = new HashMap<>();
        Map<Key, ExternalPom> boms = new LinkedHashMap<>();
        for (SourcePom source : lineage.poms()) {
            Map<Key, Version> managedHere = new HashMap<>();
            for (RawPom.Entry entry : source.pom().managedDependencies()) {
                Key key = Key.of(entry, properties);
                if ("import".equals(entry.scope()) && "pom".equals(key.type())) {
                    boms.putIfAbsent(key, new ExternalPom(key.groupId(), key.artifactId(),
                            version(entry.version(), "import in " + source.name(), properties),
                            "imported version lists are not read"));
                } else {
                    // As in Maven, the last entry wins within one POM.
                    managedHere.put(key,
                            version(entry.version(), "dependency management in " + source.name(), properties));
                }
            }
            // Nearest POM first, so the child's entry wins over its parent's.
            // As in Maven, that holds even if the child's entry has no version.
            managedHere.forEach(managed::putIfAbsent);
        }

        Optional<ExternalPom> missingParent = lineage.missing().map(missing -> new ExternalPom(
                missing.parent().groupId(), missing.parent().artifactId(),
                version(missing.parent().version(), "parent of " + missing.child(), properties), missing.why()));
        Version undeclared = new Version.Unknown(Version.Reason.NOT_DECLARED,
                undeclaredDetail(missingParent, !boms.isEmpty()));

        Map<Key, Dependency> dependencies = new LinkedHashMap<>();
        // Furthest parent first, so later entries from the child replace inherited ones.
        for (SourcePom source : lineage.poms().reversed()) {
            for (RawPom.Entry entry : source.pom().dependencies()) {
                Key key = Key.of(entry, properties);
                Version version = entry.version() == null
                        ? managed.getOrDefault(key, undeclared)
                        : version(entry.version(), "dependency in " + source.name(), properties);
                dependencies.put(key,
                        new Dependency(key.groupId(), key.artifactId(), key.type(), key.classifier(), version));
            }
        }

        return new PomReport(
                root.effectiveGroupId() == null ? "" : properties.resolveOrKeep(root.effectiveGroupId()),
                properties.resolveOrKeep(root.artifactId()),
                version(root.effectiveVersion(), "project version", properties),
                List.copyOf(dependencies.values()),
                missingParent,
                List.copyOf(boms.values()),
                root.modules(),
                lineage.poms().stream().flatMap(source -> source.pom().profiles().stream()).distinct().toList());
    }

    private Lineage readLineage(ProjectFiles files, Path rootPom) {
        List<SourcePom> poms = new ArrayList<>();
        Set<Path> visited = new LinkedHashSet<>();
        Path file = rootPom;
        RawPom pom = reader.read(files.read(file), files.name(file));
        while (true) {
            visited.add(file);
            poms.add(new SourcePom(files.name(file), pom));
            RawPom.Parent parent = pom.parent();
            if (parent == null) {
                return new Lineage(poms, Optional.empty());
            }
            String path = parent.relativePath() == null ? "../pom.xml" : parent.relativePath();
            Optional<Path> parentFile = path.isEmpty() ? Optional.empty() : files.findPom(file.getParent(), path);
            if (parentFile.isEmpty()) {
                return new Lineage(poms, Optional.of(
                        new Missing(parent, files.name(file), "not found inside the project folder")));
            }
            RawPom parentPom = reader.read(files.read(parentFile.get()), files.name(parentFile.get()));
            if (!matches(parent, parentPom)) {
                return new Lineage(poms, Optional.of(new Missing(parent, files.name(file),
                        files.name(parentFile.get()) + " has a different group, name or version")));
            }
            if (visited.contains(parentFile.get())) {
                throw new PomException("Parent POMs form a loop at " + files.name(parentFile.get()));
            }
            file = parentFile.get();
            pom = parentPom;
        }
    }

    private static boolean matches(RawPom.Parent expected, RawPom actual) {
        return Objects.equals(expected.groupId(), actual.effectiveGroupId())
                && Objects.equals(expected.artifactId(), actual.artifactId())
                && Objects.equals(expected.version(), actual.effectiveVersion());
    }

    private static Map<String, String> mergeProperties(List<SourcePom> poms) {
        Map<String, String> merged = new HashMap<>();
        poms.reversed().forEach(source -> merged.putAll(source.pom().properties()));
        RawPom root = poms.getFirst().pom();
        putIfAbsent(merged, "project.groupId", root.effectiveGroupId());
        putIfAbsent(merged, "project.artifactId", root.artifactId());
        putIfAbsent(merged, "project.version", root.effectiveVersion());
        if (root.parent() != null) {
            putIfAbsent(merged, "project.parent.groupId", root.parent().groupId());
            putIfAbsent(merged, "project.parent.artifactId", root.parent().artifactId());
            putIfAbsent(merged, "project.parent.version", root.parent().version());
        }
        return merged;
    }

    private static void putIfAbsent(Map<String, String> map, String key, String value) {
        if (value != null) {
            map.putIfAbsent(key, value);
        }
    }

    private static Version version(String text, String source, PropertyResolver properties) {
        if (text == null) {
            return new Version.Unknown(Version.Reason.NOT_DECLARED, "no version is set");
        }
        Version version = properties.resolve(text, source);
        if (version instanceof Version.Known(String value, String ignored) && !isFixed(value)) {
            return new Version.Unknown(Version.Reason.NOT_FIXED, value + " is not a single version");
        }
        return version;
    }

    private static boolean isFixed(String version) {
        return !version.startsWith("[") && !version.startsWith("(")
                && !version.equals("LATEST") && !version.equals("RELEASE");
    }

    private static String undeclaredDetail(Optional<ExternalPom> missingParent, boolean importsBoms) {
        List<String> unread = new ArrayList<>();
        missingParent.ifPresent(parent -> unread.add("parent " + parent.groupId() + ":" + parent.artifactId()));
        if (importsBoms) {
            unread.add("the imported version lists");
        }
        return unread.isEmpty()
                ? "no version is set in the project"
                : "no version is set in the project; it may come from " + String.join(" or ", unread)
                        + ", which we did not read";
    }

    /** What Maven uses to match a dependency with its managed version. */
    private record Key(String groupId, String artifactId, String type, String classifier) {
        static Key of(RawPom.Entry entry, PropertyResolver properties) {
            return new Key(
                    properties.resolveOrKeep(entry.groupId()),
                    properties.resolveOrKeep(entry.artifactId()),
                    entry.type() == null ? "jar" : properties.resolveOrKeep(entry.type()),
                    entry.classifier() == null ? "" : properties.resolveOrKeep(entry.classifier()));
        }
    }

    private record SourcePom(String name, RawPom pom) {
    }

    private record Missing(RawPom.Parent parent, String child, String why) {
    }

    /** The root POM followed by its local parents, nearest first. */
    private record Lineage(List<SourcePom> poms, Optional<Missing> missing) {
    }
}
