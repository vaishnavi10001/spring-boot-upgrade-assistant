package io.github.vaishnavi10001.upgradeassistant.gaps;

import io.github.vaishnavi10001.upgradeassistant.pom.Dependency;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/** The versions one Spring Boot release manages, from the lists made by scripts/save_boot_versions.py. */
final class BootVersions {

    private static final Pattern STABLE_VERSION = Pattern.compile("\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}");

    private final Map<String, Managed> managed;

    /**
     * @param own true if Spring Boot sets the version itself, false if it imports it from another list
     * @param property the Spring Boot property that sets the version, or empty
     */
    record Managed(String version, boolean own, String property) {
    }

    private BootVersions(Map<String, Managed> managed) {
        this.managed = managed;
    }

    /** Empty if there is no saved list for this release. */
    static Optional<BootVersions> load(String release) {
        // The release comes from an untrusted POM, so check it before using it in a path.
        if (!STABLE_VERSION.matcher(release).matches()) {
            return Optional.empty();
        }
        try (InputStream in = BootVersions.class.getResourceAsStream("/boot-versions/" + release + ".tsv")) {
            return in == null ? Optional.empty() : Optional.of(parse(in));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the saved versions for Spring Boot " + release, e);
        }
    }

    Optional<Managed> find(Dependency dependency) {
        return Optional.ofNullable(managed.get(key(dependency.groupId(), dependency.artifactId(),
                dependency.type(), dependency.classifier())));
    }

    private static BootVersions parse(InputStream in) throws IOException {
        Map<String, Managed> managed = new HashMap<>();
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        for (String line = reader.readLine(); line != null; line = reader.readLine()) {
            String[] columns = line.split("\t", -1);
            Managed entry = new Managed(columns[1], columns[2].equals("own"), columns[3]);
            for (String artifact : columns[4].split(" ")) {
                String[] parts = artifact.split(":", -1);
                managed.put(parts.length == 1
                        ? key(columns[0], artifact, "jar", "")
                        : key(columns[0], parts[0], parts[1], parts[2]), entry);
            }
        }
        return new BootVersions(managed);
    }

    private static String key(String groupId, String artifactId, String type, String classifier) {
        return String.join(":", groupId, artifactId, type, classifier);
    }
}
