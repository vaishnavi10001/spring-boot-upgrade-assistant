package io.github.vaishnavi10001.upgradeassistant.gaps;

import io.github.vaishnavi10001.upgradeassistant.pom.CompilerSettings;
import io.github.vaishnavi10001.upgradeassistant.pom.PomReport;
import io.github.vaishnavi10001.upgradeassistant.pom.Version;
import io.github.vaishnavi10001.upgradeassistant.pom.Version.Known;
import io.github.vaishnavi10001.upgradeassistant.pom.Version.Reason;
import io.github.vaishnavi10001.upgradeassistant.pom.Version.Unknown;
import java.util.Optional;

/** Finds the Java version a project is compiled for, following the compiler plugin's own order. */
final class JavaChecker {

    /** From https://docs.spring.io/spring-boot/4.2/system-requirements.html */
    private static final int MINIMUM_JAVA = 17;

    private JavaChecker() {
    }

    static JavaCheck check(PomReport project, Optional<CurrentBoot> boot) {
        Version version = javaVersion(project, boot);
        JavaCheck.Result result = JavaCheck.Result.UNKNOWN;
        if (version instanceof Known known) {
            // Java 8 and older may be written as 1.8.
            String major = known.value().startsWith("1.") ? known.value().substring(2) : known.value();
            if (major.matches("\\d{1,3}")) {
                result = Integer.parseInt(major) < MINIMUM_JAVA ? JavaCheck.Result.TOO_OLD : JavaCheck.Result.OK;
            }
        }
        return new JavaCheck(version, MINIMUM_JAVA, result);
    }

    private static Version javaVersion(PomReport project, Optional<CurrentBoot> boot) {
        CompilerSettings plugin = project.compiler();
        if (plugin.unclear()) {
            return unknown("the compiler plugin is configured in a way this tool does not interpret");
        }
        if (plugin.release().isPresent()) {
            return plugin.release().get();
        }
        // Spring Boot's own parents do not configure the plugin's Java version, but others might.
        if (project.missingParent().isPresent() && !boot.map(CurrentBoot::usesParent).orElse(false)) {
            return unknown("the parent " + project.missingParent().get().artifactId()
                    + " was not read and may set the Java version");
        }
        Version release = project.properties().get("maven.compiler.release");
        if (release != null) {
            return release;
        }
        Version source = plugin.source().orElse(project.properties().get("maven.compiler.source"));
        if (boot.map(CurrentBoot::usesStarterParent).orElse(false)) {
            // The starter parent turns java.version into the compiler setting, and defaults to 17.
            Version java = project.properties().getOrDefault("java.version",
                    new Known("17", "default of spring-boot-starter-parent"));
            // Which of the two wins depends on the Spring Boot release.
            return source == null || sameValue(source, java) ? java
                    : unknown("the compiler source and java.version settings are different");
        }
        return source != null ? source : unknown("no Java version setting that Maven uses was found");
    }

    private static boolean sameValue(Version a, Version b) {
        return a instanceof Known first && b instanceof Known second && first.value().equals(second.value());
    }

    private static Version unknown(String detail) {
        return new Unknown(Reason.NOT_DECLARED, detail);
    }
}
