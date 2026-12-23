package io.github.vaishnavi10001.upgradeassistant.pom;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.Model;
import org.apache.maven.model.io.xpp3.MavenXpp3Reader;
import org.codehaus.plexus.util.xml.pull.XmlPullParserException;
import org.springframework.stereotype.Component;

/**
 * Reads one untrusted POM exactly as written, before properties and parents are applied.
 * Maven's reader never expands entities declared in a DOCTYPE; the tests check this.
 */
@Component
class PomReader {

    /** @param name shown in error messages */
    Model read(byte[] xml, String name) {
        Model model = parse(xml, name);
        if (isBlank(model.getArtifactId())) {
            throw new PomException(name + " is not a valid Maven POM: <artifactId> is missing");
        }
        requireNames(model.getDependencies(), name);
        if (model.getDependencyManagement() != null) {
            requireNames(model.getDependencyManagement().getDependencies(), name);
        }
        return model;
    }

    private static Model parse(byte[] xml, String name) {
        try {
            // Not strict: like Maven, ignore tags this version of the library does not know.
            return new MavenXpp3Reader().read(new ByteArrayInputStream(xml), false);
        } catch (XmlPullParserException e) {
            throw new PomException(
                    name + " could not be read as a POM (line " + e.getLineNumber() + "): " + e.getMessage(), e);
        } catch (IOException e) {
            throw new PomException(name + " could not be read as a POM: " + e.getMessage(), e);
        }
    }

    private static void requireNames(List<Dependency> dependencies, String name) {
        for (Dependency dependency : dependencies) {
            if (isBlank(dependency.getGroupId()) || isBlank(dependency.getArtifactId())) {
                throw new PomException(
                        name + " is not a valid Maven POM: a dependency has no <groupId> or <artifactId>");
            }
        }
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }
}
