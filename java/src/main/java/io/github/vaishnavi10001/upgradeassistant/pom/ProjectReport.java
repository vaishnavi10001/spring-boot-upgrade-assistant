package io.github.vaishnavi10001.upgradeassistant.pom;

import java.util.List;

/**
 * Every POM read in a project, starting with the root.
 *
 * @param notRead modules that were named but could not be read, so a plan does not silently miss them
 */
public record ProjectReport(List<PomFile> poms, List<ModuleNotRead> notRead) {

    /** @param file path of the POM inside the project */
    public record PomFile(String file, PomReport report) {
    }

    public record ModuleNotRead(String module, String reason) {
    }

    public PomReport root() {
        return poms.getFirst().report();
    }
}
