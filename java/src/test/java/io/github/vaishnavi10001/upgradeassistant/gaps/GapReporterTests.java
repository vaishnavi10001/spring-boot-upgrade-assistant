package io.github.vaishnavi10001.upgradeassistant.gaps;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.vaishnavi10001.upgradeassistant.pom.PomResolver;
import io.github.vaishnavi10001.upgradeassistant.pom.Version;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
class GapReporterTests {

    private static final String BOOT = "org.springframework.boot";
    private static final String JACKSON = "com.fasterxml.jackson.core";

    @TempDir
    Path project;
    @Autowired
    PomResolver resolver;
    @Autowired
    GapReporter reporter;

    // Gap types

    @Test
    void dependencyWithoutVersionMovesWithBoot() throws IOException {
        VersionGap gap = onlyGap(parent("3.3.5") + dependency(BOOT, "spring-boot-starter-data-jpa", null));
        assertGap(gap, GapType.MOVES_WITH_BOOT, "3.3.5", "4.2.1");
    }

    @Test
    void versionFromAListThatBootImportsIsFound() throws IOException {
        VersionGap gap = onlyGap(parent("3.3.5") + dependency(JACKSON, "jackson-databind", null));
        assertGap(gap, GapType.MOVES_WITH_BOOT, "2.17.2", "2.21.9");
    }

    @Test
    void versionWrittenInProjectNeedsReview() throws IOException {
        VersionGap gap = onlyGap(parent("3.3.5") + dependency(JACKSON, "jackson-databind", "2.15.0"));
        assertGap(gap, GapType.SET_BY_PROJECT, "2.15.0", "2.21.9");
    }

    @Test
    void dependencyMissingFromTargetIsNoLongerManaged() throws IOException {
        VersionGap gap = onlyGap(parent("3.3.5") + dependency(BOOT, "spring-boot-starter-undertow", null));
        assertGap(gap, GapType.NO_LONGER_MANAGED, "3.3.5", null);
    }

    @Test
    void dependencyBootDoesNotManageIsListedSeparately() throws IOException {
        GapReport report = report(parent("3.3.5") + dependency("com.google.guava", "guava", "33.0.0-jre"));
        assertThat(report.gaps()).isEmpty();
        assertThat(report.notManagedByBoot()).singleElement()
                .satisfies(d -> assertThat(d.artifactId()).isEqualTo("guava"));
    }

    @Test
    void undefinedPropertyStaysUnknown() throws IOException {
        VersionGap gap = onlyGap(parent("3.3.5") + dependency(JACKSON, "jackson-databind", "${missing}"));
        assertThat(gap.gap()).isEqualTo(GapType.UNKNOWN);
        assertThat(gap.current()).isInstanceOf(Version.Unknown.class);
        assertThat(gap.target()).isEqualTo("2.21.9");
    }

    // Overrides

    @Test
    void propertyForBootsOwnEntryGivesTheProjectsVersion() throws IOException {
        VersionGap gap = onlyGap(parent("3.3.5") + "<properties><h2.version>2.1.214</h2.version></properties>"
                + dependency("com.h2database", "h2", null));
        assertThat(gap.gap()).isEqualTo(GapType.SET_BY_PROJECT);
        assertThat(((Version.Known) gap.current()).value()).isEqualTo("2.1.214");
        assertThat(gap.note()).contains("h2.version");
    }

    @Test
    void propertyForAnImportedListLeavesTheLibraryVersionUnknown() throws IOException {
        VersionGap gap = onlyGap(parent("3.3.5")
                + "<properties><jackson-bom.version>2.15.0</jackson-bom.version></properties>"
                + dependency(JACKSON, "jackson-databind", null));
        assertThat(gap.gap()).isEqualTo(GapType.SET_BY_PROJECT);
        assertThat(gap.current()).isInstanceOf(Version.Unknown.class);
        assertThat(gap.note()).contains("4.2.1 does not use that property");
    }

    @Test
    void propertyHasNoEffectWhenBootIsImported() throws IOException {
        VersionGap gap = onlyGap(imports(bom(BOOT, "spring-boot-dependencies", "3.3.5"))
                + "<properties><h2.version>2.1.214</h2.version></properties>"
                + dependency("com.h2database", "h2", null));
        assertThat(gap.gap()).isEqualTo(GapType.MOVES_WITH_BOOT);
    }

    // Other lists the project imports

    @Test
    void unreadListMakesVersionsBootImportsUncertain() throws IOException {
        GapReport report = report(parent("3.3.5") + imports(bom("x", "other-bom", "1"))
                + "<dependencies>" + entry(BOOT, "spring-boot-starter-web", null)
                + entry(JACKSON, "jackson-databind", null) + "</dependencies>");
        assertGap(report.gaps().getFirst(), GapType.MOVES_WITH_BOOT, "3.3.5", "4.2.1");
        assertThat(report.gaps().get(1).gap()).isEqualTo(GapType.UNKNOWN);
        assertThat(report.gaps().get(1).note()).contains("2.17.2").contains("x:other-bom");
    }

    @Test
    void firstImportedListWins() throws IOException {
        String boot = bom(BOOT, "spring-boot-dependencies", "3.3.5");
        String other = bom("x", "other-bom", "1");
        String web = dependency(BOOT, "spring-boot-starter-web", null);
        assertThat(onlyGap(imports(boot + other) + web).gap()).isEqualTo(GapType.MOVES_WITH_BOOT);
        assertThat(onlyGap(imports(other + boot) + web).gap()).isEqualTo(GapType.UNKNOWN);
    }

    // Projects that cannot be compared

    @ParameterizedTest
    @CsvSource({"2.7.18, from Spring Boot 3", "4.0.0, from Spring Boot 3", "3.4.0-SNAPSHOT, no saved version list",
        "3.999.0, no saved version list", "3./../../application, no saved version list", "${boot}, is unknown"})
    void unsupportedBootVersionGivesAReasonAndNoGaps(String version, String reason) throws IOException {
        GapReport report = report(parent(version) + dependency(BOOT, "spring-boot-starter-web", null));
        assertThat(report.problem()).contains(reason);
        assertThat(report.gaps()).isEmpty();
        assertThat(report.notManagedByBoot()).isEmpty();
    }

    @Test
    void projectWithoutBootGivesAReason() throws IOException {
        assertThat(report("").problem()).contains("no Spring Boot parent");
    }

    // Java version

    @ParameterizedTest
    @CsvSource({"11, TOO_OLD", "1.8, TOO_OLD", "17, OK", "21, OK", "${missing}, UNKNOWN", "latest, UNKNOWN"})
    void checksJavaVersion(String version, JavaCheck.Result expected) throws IOException {
        String properties = "<properties><java.version>" + version + "</java.version></properties>";
        assertThat(report(parent("3.3.5") + properties).java().result()).isEqualTo(expected);
    }

    @Test
    void starterParentProvidesADefaultJavaVersion() throws IOException {
        assertThat(report(parent("3.3.5")).java().current())
                .isEqualTo(new Version.Known("17", "default of spring-boot-starter-parent"));
    }

    @Test
    void javaVersionPropertyMeansNothingWithoutTheStarterParent() throws IOException {
        assertThat(report("<properties><java.version>11</java.version></properties>").java().result())
                .isEqualTo(JavaCheck.Result.UNKNOWN);
        assertThat(report("<properties><maven.compiler.source>11</maven.compiler.source></properties>").java().result())
                .isEqualTo(JavaCheck.Result.TOO_OLD);
    }

    @ParameterizedTest
    @CsvSource({
        "<release>11</release>, 11, TOO_OLD",
        "<release>${java.version}</release>, 17, OK",
        "<source>17</source>, 17, OK",
        "<source>11</source>, , UNKNOWN",
        "<release>${missing}</release>, , UNKNOWN",
        "<release/>, , UNKNOWN",
        "<compilerArgs><arg>--release</arg><arg>11</arg></compilerArgs>, , UNKNOWN",
        "<parameters>true</parameters>, 17, OK"})
    void compilerPluginSettingsWinOverProperties(String setting, String version, JavaCheck.Result result)
            throws IOException {
        String configuration = "<configuration>" + setting + "</configuration>";
        for (String build : new String[] {plugin(configuration),
                "<pluginManagement>" + plugin(configuration) + "</pluginManagement>"}) {
            JavaCheck java = report(parent("3.3.5") + "<properties><java.version>17</java.version></properties>"
                    + "<build>" + build + "</build>").java();
            assertThat(java.result()).isEqualTo(result);
            if (version != null) {
                assertThat(((Version.Known) java.current()).value()).isEqualTo(version);
            }
        }
    }

    @Test
    void pluginSettingsWinOverPluginManagement() throws IOException {
        JavaCheck java = report(parent("3.3.5") + "<build><pluginManagement>"
                + plugin("<configuration><release>21</release></configuration>") + "</pluginManagement>"
                + plugin("<configuration><release>11</release></configuration>") + "</build>").java();
        assertThat(java.result()).isEqualTo(JavaCheck.Result.TOO_OLD);
    }

    @Test
    void javaVersionSetForOneExecutionIsUnknown() throws IOException {
        JavaCheck java = report(parent("3.3.5") + "<build>" + plugin("<executions><execution><configuration>"
                + "<release>11</release></configuration></execution></executions>") + "</build>").java();
        assertThat(java.result()).isEqualTo(JavaCheck.Result.UNKNOWN);
    }

    @Test
    void unreadCompanyParentMakesJavaPropertiesUncertain() throws IOException {
        String parent = "<parent><groupId>x</groupId><artifactId>company</artifactId><version>1</version></parent>";
        assertThat(report(parent + "<properties><maven.compiler.release>17</maven.compiler.release></properties>")
                .java().result()).isEqualTo(JavaCheck.Result.UNKNOWN);
    }

    // Output and saved data

    @Test
    void reportIsAvailableAsJson() throws IOException {
        JsonNode json = JsonMapper.shared().readTree(reporter.toJson(
                report(parent("3.3.5") + dependency(JACKSON, "jackson-databind", "2.15.0"))));
        assertThat(json.at("/targetBoot").asString()).isEqualTo("4.2.1");
        assertThat(json.at("/java/result").asString()).isEqualTo("OK");
        assertThat(json.at("/gaps/0/current/value").asString()).isEqualTo("2.15.0");
        assertThat(json.at("/gaps/0/target").asString()).isEqualTo("2.21.9");
        assertThat(json.at("/gaps/0/gap").asString()).isEqualTo("SET_BY_PROJECT");
    }

    @ParameterizedTest
    @ValueSource(strings = {"3.0.0", "3.1.0", "3.2.0", "3.3.0", "3.4.0", "3.5.0"})
    void hasSavedListsForEveryBoot3Line(String version) throws IOException {
        VersionGap gap = onlyGap(parent(version) + dependency(BOOT, "spring-boot-starter-web", null));
        assertGap(gap, GapType.MOVES_WITH_BOOT, version, "4.2.1");
    }

    // Helpers

    private GapReport report(String body) throws IOException {
        Files.writeString(project.resolve("pom.xml"),
                "<project><groupId>g</groupId><artifactId>app</artifactId><version>1</version>" + body + "</project>");
        return reporter.report(resolver.resolve(project));
    }

    private VersionGap onlyGap(String body) throws IOException {
        GapReport report = report(body);
        assertThat(report.problem()).isEmpty();
        assertThat(report.gaps()).hasSize(1);
        return report.gaps().getFirst();
    }

    private static void assertGap(VersionGap gap, GapType type, String current, String target) {
        assertThat(gap.gap()).isEqualTo(type);
        assertThat(gap.current()).isInstanceOfSatisfying(Version.Known.class,
                known -> assertThat(known.value()).isEqualTo(current));
        assertThat(gap.target()).isEqualTo(target);
    }

    private static String parent(String version) {
        return "<parent><groupId>" + BOOT + "</groupId><artifactId>spring-boot-starter-parent</artifactId><version>"
                + version + "</version><relativePath/></parent>";
    }

    private static String plugin(String content) {
        return "<plugins><plugin><artifactId>maven-compiler-plugin</artifactId>" + content + "</plugin></plugins>";
    }

    private static String entry(String groupId, String artifactId, String version) {
        return "<dependency><groupId>" + groupId + "</groupId><artifactId>" + artifactId + "</artifactId>"
                + (version == null ? "" : "<version>" + version + "</version>") + "</dependency>";
    }

    private static String dependency(String groupId, String artifactId, String version) {
        return "<dependencies>" + entry(groupId, artifactId, version) + "</dependencies>";
    }

    private static String bom(String groupId, String artifactId, String version) {
        return entry(groupId, artifactId, version)
                .replace("</dependency>", "<type>pom</type><scope>import</scope></dependency>");
    }

    private static String imports(String boms) {
        return "<dependencyManagement><dependencies>" + boms + "</dependencies></dependencyManagement>";
    }
}
