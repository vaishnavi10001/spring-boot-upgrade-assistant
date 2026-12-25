package io.github.vaishnavi10001.upgradeassistant.mcp;

import io.github.vaishnavi10001.upgradeassistant.gaps.GapReporter;
import io.github.vaishnavi10001.upgradeassistant.gaps.ProjectGaps;
import io.github.vaishnavi10001.upgradeassistant.pom.ProjectReport;
import io.github.vaishnavi10001.upgradeassistant.pom.PomResolver;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

/** The tools an AI agent can call over MCP. */
@Component
class UpgradeTools {

    private final AllowedFolder allowedFolder;
    private final PomResolver resolver;
    private final GapReporter gapReporter;

    UpgradeTools(AllowedFolder allowedFolder, PomResolver resolver, GapReporter gapReporter) {
        this.allowedFolder = allowedFolder;
        this.resolver = resolver;
        this.gapReporter = gapReporter;
    }

    @McpTool(name = "read_dependencies",
            description = "Lists the dependencies and versions of a Maven project and all its modules. Versions "
                    + "that cannot be determined are marked unknown, with a reason. An empty scope normally "
                    + "means compile. Only reads files; never builds the project.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    ProjectReport readDependencies(@McpToolParam(description = "Folder that contains the project's pom.xml") String projectPath) {
        return resolver.resolve(allowedFolder.project(projectPath));
    }

    @McpTool(name = "get_version_gaps",
            description = "Compares a Maven project and all its modules with Spring Boot " + GapReporter.TARGET_BOOT
                    + ". Shows each dependency's current and target version and the kind of change, lists dependencies "
                    + "Spring Boot does not manage, and checks the Java version. If 'problem' is not empty, that "
                    + "POM could not be compared. Only reads files; never builds the project.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    ProjectGaps getVersionGaps(@McpToolParam(description = "Folder that contains the project's pom.xml") String projectPath) {
        return gapReporter.report(resolver.resolve(allowedFolder.project(projectPath)));
    }
}
