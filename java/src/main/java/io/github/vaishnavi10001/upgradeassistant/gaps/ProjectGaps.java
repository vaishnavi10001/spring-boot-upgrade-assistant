package io.github.vaishnavi10001.upgradeassistant.gaps;

import io.github.vaishnavi10001.upgradeassistant.pom.ProjectReport.ModuleNotRead;
import java.util.List;

/** The version gaps of every POM read in a project, starting with the root. */
public record ProjectGaps(List<PomGaps> poms, List<ModuleNotRead> notRead) {

    /** @param file path of the POM inside the project */
    public record PomGaps(String file, GapReport report) {
    }
}
