package io.github.vaishnavi10001.upgradeassistant.mcp;

import io.github.vaishnavi10001.upgradeassistant.pom.PomException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The one folder whose projects may be read. It is set when the server starts, because
 * project paths come from an AI model that reads untrusted text.
 */
@Component
class AllowedFolder {

    private final Path root;

    AllowedFolder(@Value("${upgrade-assistant.allowed-folder:}") String folder) {
        if (folder.isBlank()) {
            throw new IllegalStateException(
                    "Set the folder that holds your projects: --upgrade-assistant.allowed-folder=/path/to/projects");
        }
        try {
            root = Path.of(folder).toRealPath();
        } catch (IOException e) {
            throw new IllegalStateException("The allowed folder does not exist: " + folder, e);
        }
    }

    /** Accepts a full path, or one relative to the allowed folder. */
    Path project(String path) {
        try {
            Path requested = root.resolve(path).normalize();
            // Checked before touching the disk, then again after following symlinks.
            if (requested.startsWith(root)) {
                Path real = requested.toRealPath();
                if (real.startsWith(root) && Files.isDirectory(real)) {
                    return real;
                }
            }
        } catch (IOException | InvalidPathException e) {
            // Same answer as below, so the caller cannot learn what exists elsewhere.
        }
        throw new PomException("No such project folder inside the allowed folder: " + path);
    }
}
