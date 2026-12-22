package io.github.vaishnavi10001.upgradeassistant.pom;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;

/** Read-only access to a submitted project. Never opens a file outside its folder. */
final class ProjectFiles {

    static final int MAX_BYTES = 1024 * 1024;

    private final Path root;

    ProjectFiles(Path folder) {
        try {
            root = folder.toRealPath();
        } catch (IOException e) {
            throw new PomException("Project folder not found: " + folder, e);
        }
        if (!Files.isDirectory(root)) {
            throw new PomException("Not a folder: " + folder);
        }
    }

    Path root() {
        return root;
    }

    /** Finds a POM, given a path to the file or its folder. Empty if missing or outside the project. */
    Optional<Path> findPom(Path directory, String relativePath) {
        try {
            Optional<Path> found = locate(directory.resolve(relativePath));
            if (found.isPresent() && Files.isDirectory(found.get())) {
                found = locate(found.get().resolve("pom.xml"));
            }
            return found.filter(Files::isRegularFile);
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
    }

    private Optional<Path> locate(Path path) {
        Path normalized = path.normalize();
        // Checked before touching the disk, so outside paths are not even probed.
        if (!normalized.startsWith(root)) {
            return Optional.empty();
        }
        try {
            // Checked again after following symlinks, which may lead outside.
            Path real = normalized.toRealPath();
            return real.startsWith(root) ? Optional.of(real) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    byte[] read(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            byte[] content = in.readNBytes(MAX_BYTES + 1);
            if (content.length > MAX_BYTES) {
                throw new PomException(name(file) + " is larger than 1 MB");
            }
            return content;
        } catch (IOException e) {
            throw new PomException("Could not read " + name(file), e);
        }
    }

    String name(Path file) {
        return root.relativize(file).toString();
    }
}
