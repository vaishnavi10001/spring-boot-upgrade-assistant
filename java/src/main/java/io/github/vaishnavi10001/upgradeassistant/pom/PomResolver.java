package io.github.vaishnavi10001.upgradeassistant.pom;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.apache.maven.model.Build;
import org.apache.maven.model.Model;
import org.apache.maven.model.Parent;
import org.apache.maven.model.Profile;
import org.springframework.stereotype.Component;

/**
 * Works out dependency versions from a project's root POM and the parents stored beside it.
 * Only reads files: it never runs Maven and never uses the network.
 */
@Component
public class PomResolver {

    static final int MAX_MODULES = 50;

    private final PomReader reader;

    PomResolver(PomReader reader) {
        this.reader = reader;
    }

    /** Reads the root POM and all its modules. Fails only if the root cannot be read. */
    public ProjectReport resolve(Path projectFolder) {
        ProjectFiles files = new ProjectFiles(projectFolder);
        Path rootPom = files.findPom(files.root(), "pom.xml").orElseThrow(
                () -> new PomException("No pom.xml inside the project folder: " + projectFolder));

        List<ProjectReport.PomFile> poms = new ArrayList<>();
        List<ProjectReport.ModuleNotRead> notRead = new ArrayList<>();
        Set<Path> seen = new HashSet<>(Set.of(rootPom));
        Deque<Path> waiting = new ArrayDeque<>(List.of(rootPom));
        while (!waiting.isEmpty()) {
            Path pom = waiting.remove();
            PomReport report;
            try {
                report = resolvePom(files, pom);
            } catch (PomException e) {
                if (pom.equals(rootPom)) {
                    throw e;
                }
                notRead.add(new ProjectReport.ModuleNotRead(files.name(pom), e.getMessage()));
                continue;
            }
            poms.add(new ProjectReport.PomFile(files.name(pom), report));
            for (String module : report.modules()) {
                Optional<Path> modulePom = files.findPom(pom.getParent(), module);
                if (modulePom.isEmpty()) {
                    notRead.add(new ProjectReport.ModuleNotRead(module,
                            "named in " + files.name(pom) + " but not found inside the project folder"));
                } else if (seen.contains(modulePom.get())) {
                    // Already read or waiting, so modules that name each other cannot loop forever.
                    continue;
                } else if (seen.size() > MAX_MODULES) {
                    notRead.add(new ProjectReport.ModuleNotRead(module,
                            "only the first " + MAX_MODULES + " modules are read"));
                } else {
                    seen.add(modulePom.get());
                    waiting.add(modulePom.get());
                }
            }
        }
        return new ProjectReport(List.copyOf(poms), List.copyOf(notRead));
    }

    private PomReport resolvePom(ProjectFiles files, Path pomFile) {
        Lineage lineage = readLineage(files, pomFile);
        Model root = lineage.poms().getFirst().pom();
        PropertyResolver properties = new PropertyResolver(mergeProperties(lineage.poms()));

        Map<Key, Managed> managed = new HashMap<>();
        Map<Key, ExternalPom> boms = new LinkedHashMap<>();
        for (SourcePom source : lineage.poms()) {
            Map<Key, Managed> managedHere = new HashMap<>();
            for (org.apache.maven.model.Dependency entry : managedDependencies(source.pom())) {
                Key key = Key.of(entry, properties);
                if ("import".equals(entry.getScope()) && "pom".equals(key.type())) {
                    boms.putIfAbsent(key, new ExternalPom(key.groupId(), key.artifactId(),
                            version(entry.getVersion(), "import in " + source.name(), properties),
                            "imported version lists are not read"));
                } else {
                    // As in Maven, the last entry wins within one POM.
                    managedHere.put(key, new Managed(scope(entry, properties),
                            version(entry.getVersion(), "dependency management in " + source.name(), properties)));
                }
            }
            // Nearest POM first, so the child's entry wins over its parent's.
            // As in Maven, that holds even if the child's entry has no version.
            managedHere.forEach(managed::putIfAbsent);
        }

        Optional<ExternalPom> missingParent = lineage.missing().map(missing -> new ExternalPom(
                missing.parent().getGroupId(), missing.parent().getArtifactId(),
                version(missing.parent().getVersion(), "parent of " + missing.child(), properties), missing.why()));
        Version undeclared = new Version.Unknown(Version.Reason.NOT_DECLARED,
                undeclaredDetail(missingParent, !boms.isEmpty()));

        Map<Key, Dependency> dependencies = new LinkedHashMap<>();
        // Furthest parent first, so later entries from the child replace inherited ones.
        for (SourcePom source : lineage.poms().reversed()) {
            for (org.apache.maven.model.Dependency entry : source.pom().getDependencies()) {
                Key key = Key.of(entry, properties);
                Managed defaults = managed.getOrDefault(key, new Managed("", undeclared));
                Version version = isBlank(entry.getVersion())
                        ? defaults.version()
                        : version(entry.getVersion(), "dependency in " + source.name(), properties);
                String scope = scope(entry, properties);
                dependencies.put(key, new Dependency(key.groupId(), key.artifactId(), key.type(), key.classifier(),
                        scope.isEmpty() ? defaults.scope() : scope, version));
            }
        }

        return new PomReport(
                groupId(root) == null ? "" : properties.resolveOrKeep(groupId(root)),
                properties.resolveOrKeep(root.getArtifactId()),
                version(version(root), "project version", properties),
                resolvedProperties(lineage.poms(), properties),
                compilerSettings(lineage.poms(), properties),
                List.copyOf(dependencies.values()),
                missingParent,
                List.copyOf(boms.values()),
                List.copyOf(root.getModules()),
                lineage.poms().stream().flatMap(source -> source.pom().getProfiles().stream().map(Profile::getId)).distinct().toList());
    }

    private Lineage readLineage(ProjectFiles files, Path rootPom) {
        List<SourcePom> poms = new ArrayList<>();
        Set<Path> visited = new LinkedHashSet<>();
        Path file = rootPom;
        Model pom = reader.read(files.read(file), files.name(file));
        while (true) {
            visited.add(file);
            poms.add(new SourcePom(files.name(file), pom));
            Parent parent = pom.getParent();
            if (parent == null) {
                return new Lineage(poms, Optional.empty());
            }
            // The library fills in Maven's default, ../pom.xml. Empty means "do not look locally".
            String path = parent.getRelativePath();
            Optional<Path> parentFile = isBlank(path) ? Optional.empty() : files.findPom(file.getParent(), path);
            if (parentFile.isEmpty()) {
                return new Lineage(poms, Optional.of(
                        new Missing(parent, files.name(file), "not found inside the project folder")));
            }
            Model parentPom = reader.read(files.read(parentFile.get()), files.name(parentFile.get()));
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

    private static List<org.apache.maven.model.Dependency> managedDependencies(Model pom) {
        return pom.getDependencyManagement() == null ? List.of() : pom.getDependencyManagement().getDependencies();
    }

    /** The POM's own group, or the one it inherits. */
    private static String groupId(Model pom) {
        return isBlank(pom.getGroupId()) && pom.getParent() != null
                ? pom.getParent().getGroupId() : pom.getGroupId();
    }

    private static String version(Model pom) {
        return isBlank(pom.getVersion()) && pom.getParent() != null
                ? pom.getParent().getVersion() : pom.getVersion();
    }

    private static String scope(org.apache.maven.model.Dependency entry, PropertyResolver properties) {
        return isBlank(entry.getScope()) ? "" : properties.resolveOrKeep(entry.getScope());
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }

    private static boolean matches(Parent expected, Model actual) {
        return Objects.equals(expected.getGroupId(), groupId(actual))
                && Objects.equals(expected.getArtifactId(), actual.getArtifactId())
                && Objects.equals(expected.getVersion(), version(actual));
    }

    private static Map<String, String> mergeProperties(List<SourcePom> poms) {
        Map<String, String> merged = new HashMap<>();
        poms.reversed().forEach(source -> source.pom().getProperties()
                .forEach((name, value) -> merged.put((String) name, (String) value)));
        Model root = poms.getFirst().pom();
        putIfAbsent(merged, "project.groupId", groupId(root));
        putIfAbsent(merged, "project.artifactId", root.getArtifactId());
        putIfAbsent(merged, "project.version", version(root));
        if (root.getParent() != null) {
            putIfAbsent(merged, "project.parent.groupId", root.getParent().getGroupId());
            putIfAbsent(merged, "project.parent.artifactId", root.getParent().getArtifactId());
            putIfAbsent(merged, "project.parent.version", root.getParent().getVersion());
        }
        return merged;
    }

    private static Map<String, Version> resolvedProperties(List<SourcePom> poms, PropertyResolver properties) {
        Map<String, Version> resolved = new TreeMap<>();
        for (SourcePom source : poms) {
            source.pom().getProperties().forEach((name, value) -> resolved.computeIfAbsent((String) name,
                    key -> properties.resolve((String) value, "property " + key + " in " + source.name())));
        }
        return Collections.unmodifiableMap(resolved);
    }

    private static CompilerSettings compilerSettings(List<SourcePom> poms, PropertyResolver properties) {
        Optional<Version> release = Optional.empty();
        Optional<Version> source = Optional.empty();
        boolean unclear = false;
        // As in Maven, every POM's own plugin settings win over any plugin management.
        for (boolean isManaged : new boolean[] {false, true}) {
            for (SourcePom pom : poms) {
                Build build = pom.pom().getBuild();
                CompilerPlugin compiler = CompilerPlugin.in(
                        isManaged && build != null ? build.getPluginManagement() : build);
                String origin = "compiler plugin in " + pom.name();
                if (release.isEmpty() && compiler.release() != null) {
                    release = Optional.of(properties.resolve(compiler.release(), origin));
                }
                if (source.isEmpty() && compiler.source() != null) {
                    source = Optional.of(properties.resolve(compiler.source(), origin));
                }
                unclear |= compiler.unclear();
            }
        }
        return new CompilerSettings(release, source, unclear);
    }

    private static void putIfAbsent(Map<String, String> map, String key, String value) {
        if (value != null) {
            map.putIfAbsent(key, value);
        }
    }

    private static Version version(String text, String source, PropertyResolver properties) {
        if (isBlank(text)) {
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
        static Key of(org.apache.maven.model.Dependency entry, PropertyResolver properties) {
            return new Key(
                    properties.resolveOrKeep(entry.getGroupId()),
                    properties.resolveOrKeep(entry.getArtifactId()),
                    isBlank(entry.getType()) ? "jar" : properties.resolveOrKeep(entry.getType()),
                    isBlank(entry.getClassifier()) ? "" : properties.resolveOrKeep(entry.getClassifier()));
        }
    }

    /** What dependency management sets for a library. */
    private record Managed(String scope, Version version) {
    }

    private record SourcePom(String name, Model pom) {
    }

    private record Missing(Parent parent, String child, String why) {
    }

    /** The root POM followed by its local parents, nearest first. */
    private record Lineage(List<SourcePom> poms, Optional<Missing> missing) {
    }
}
