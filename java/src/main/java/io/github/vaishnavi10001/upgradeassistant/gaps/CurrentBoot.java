package io.github.vaishnavi10001.upgradeassistant.gaps;

import io.github.vaishnavi10001.upgradeassistant.pom.ExternalPom;
import io.github.vaishnavi10001.upgradeassistant.pom.PomReport;
import io.github.vaishnavi10001.upgradeassistant.pom.Version;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * How the project uses Spring Boot today.
 *
 * @param usesParent true if properties in the project can change Spring Boot's versions
 * @param usesStarterParent true if the project also inherits the starter parent's Java settings
 * @param mayOverride unread POMs whose versions could win over the ones Spring Boot imports
 */
record CurrentBoot(Version version, boolean usesParent, boolean usesStarterParent, List<String> mayOverride) {

    private static final String GROUP = "org.springframework.boot";
    private static final String STARTER_PARENT = "spring-boot-starter-parent";
    private static final String DEPENDENCIES = "spring-boot-dependencies";

    static Optional<CurrentBoot> find(PomReport project) {
        Optional<ExternalPom> parent = project.missingParent();
        List<ExternalPom> imports = project.importedBoms();

        if (parent.isPresent() && (is(parent.get(), STARTER_PARENT) || is(parent.get(), DEPENDENCIES))) {
            return Optional.of(new CurrentBoot(parent.get().version(), true, is(parent.get(), STARTER_PARENT),
                    imports.stream().map(CurrentBoot::name).toList()));
        }
        for (int i = 0; i < imports.size(); i++) {
            if (is(imports.get(i), DEPENDENCIES)) {
                // Maven gives the first import priority, and a parent's own entries beat any import.
                List<ExternalPom> before = new ArrayList<>(imports.subList(0, i));
                parent.ifPresent(before::add);
                return Optional.of(new CurrentBoot(imports.get(i).version(), false, false,
                        before.stream().map(CurrentBoot::name).toList()));
            }
        }
        return Optional.empty();
    }

    private static boolean is(ExternalPom pom, String artifactId) {
        return GROUP.equals(pom.groupId()) && artifactId.equals(pom.artifactId());
    }

    private static String name(ExternalPom pom) {
        return pom.groupId() + ":" + pom.artifactId();
    }
}
