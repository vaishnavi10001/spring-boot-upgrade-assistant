package io.github.vaishnavi10001.upgradeassistant.pom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PomResolverTests {

    private static final String LOCAL_PARENT = """
            <parent><groupId>g</groupId><artifactId>parent</artifactId><version>1</version>
            <relativePath>parent/pom.xml</relativePath></parent>""";
    private static final String BOOT_PARENT = """
            <parent><groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-parent</artifactId><version>3.3.5</version></parent>""";

    @TempDir
    Path temp;
    Path project;

    private final PomResolver resolver = new PomResolver(new PomReader());

    @BeforeEach
    void createProject() throws IOException {
        project = Files.createDirectory(temp.resolve("project"));
    }

    // Properties

    @Test
    void readsVersionWrittenOnDependency() throws IOException {
        pom("pom.xml", dependencies(dependency("lib", "1.2")));
        assertKnown("lib", "1.2", "dependency in pom.xml");
    }

    @Test
    void resolvesNestedProperties() throws IOException {
        pom("pom.xml", "<properties><a>${b}.1</a><b>33</b></properties>" + dependencies(dependency("lib", "${a}-jre")));
        assertKnown("lib", "33.1-jre", "dependency in pom.xml, through property a");
    }

    @Test
    void resolvesProjectVersionInheritedFromParentElement() throws IOException {
        write("pom.xml", "<project>" + BOOT_PARENT + "<artifactId>app</artifactId>"
                + dependencies(dependency("lib", "${project.version}")) + "</project>");
        assertKnown("lib", "3.3.5", "dependency in pom.xml, through property project.version");
    }

    @Test
    void undefinedPropertyIsUnknown() throws IOException {
        pom("pom.xml", dependencies(dependency("lib", "${foo.version}")));
        assertUnknown("lib", Version.Reason.PROPERTY_NOT_FOUND);
    }

    @Test
    void environmentAndSystemPropertiesAreNotRead() throws IOException {
        pom("pom.xml", dependencies(dependency("lib", "${env.PATH}"), dependency("other", "${user.home}")));
        assertUnknown("lib", Version.Reason.PROPERTY_NOT_FOUND);
        assertUnknown("other", Version.Reason.PROPERTY_NOT_FOUND);
    }

    @Test
    void propertyLoopIsUnknown() throws IOException {
        pom("pom.xml", "<properties><a>${b}</a><b>${a}</b></properties>" + dependencies(dependency("lib", "${a}")));
        assertUnknown("lib", Version.Reason.PROPERTY_LOOP);
    }

    @Test
    void propertiesThatGrowExponentiallyAreUnknown() throws IOException {
        StringBuilder properties = new StringBuilder("<properties><p0></p0>");
        for (int i = 1; i <= 60; i++) {
            properties.append("<p%d>${p%d}${p%d}</p%d>".formatted(i, i - 1, i - 1, i));
        }
        pom("pom.xml", properties + "</properties>" + dependencies(dependency("lib", "${p60}")));
        assertUnknown("lib", Version.Reason.TOO_COMPLEX);
    }

    @ParameterizedTest
    @ValueSource(strings = {"[1.0,2.0)", "(,1.0]", "LATEST", "RELEASE"})
    void versionThatIsNotFixedIsUnknown(String version) throws IOException {
        pom("pom.xml", dependencies(dependency("lib", version)));
        assertUnknown("lib", Version.Reason.NOT_FIXED);
        assertThat(((Version.Unknown) versionOf("lib")).detail()).contains(version);
    }

    // Parents and dependency management

    @Test
    void usesOwnDependencyManagement() throws IOException {
        pom("pom.xml", managed(dependency("lib", "2")) + dependencies(dependency("lib", null)));
        assertKnown("lib", "2", "dependency management in pom.xml");
    }

    @Test
    void lastDuplicateManagedEntryWins() throws IOException {
        pom("pom.xml", managed(dependency("lib", "1"), dependency("lib", "2")) + dependencies(dependency("lib", null)));
        assertKnown("lib", "2", "dependency management in pom.xml");
    }

    @Test
    void versionOnDependencyBeatsDependencyManagement() throws IOException {
        pom("pom.xml", managed(dependency("lib", "2")) + dependencies(dependency("lib", "3")));
        assertKnown("lib", "3", "dependency in pom.xml");
    }

    @Test
    void managedVersionForAnotherClassifierIsNotUsed() throws IOException {
        pom("pom.xml", managed("<dependency><groupId>g</groupId><artifactId>lib</artifactId>"
                + "<version>2</version><classifier>tests</classifier></dependency>")
                + dependencies(dependency("lib", null)));
        assertUnknown("lib", Version.Reason.NOT_DECLARED);
    }

    @Test
    void usesLocalParentAndLetsChildOverrideItsProperties() throws IOException {
        parentPom("<properties><v>1</v></properties>" + managed(dependency("lib", "${v}"))
                + dependencies(dependency("inherited", "5")));
        pom("pom.xml", LOCAL_PARENT + "<properties><v>2</v></properties>" + dependencies(dependency("lib", null)));

        assertKnown("lib", "2", "dependency management in parent/pom.xml, through property v");
        assertKnown("inherited", "5", "dependency in parent/pom.xml");
        assertThat(resolver.resolve(project).root().missingParent()).isEmpty();
    }

    @Test
    void childManagedEntryWithoutVersionHidesParentsVersion() throws IOException {
        parentPom(managed(dependency("lib", "2")));
        pom("pom.xml", LOCAL_PARENT + managed(dependency("lib", null)) + dependencies(dependency("lib", null)));
        assertUnknown("lib", Version.Reason.NOT_DECLARED);
    }

    @Test
    void parentThatIsNotInProjectIsReportedInSeparateFields() throws IOException {
        pom("pom.xml", BOOT_PARENT + dependencies(dependency("lib", null)));

        ExternalPom missing = resolver.resolve(project).root().missingParent().orElseThrow();
        assertThat(missing.groupId()).isEqualTo("org.springframework.boot");
        assertThat(missing.artifactId()).isEqualTo("spring-boot-starter-parent");
        assertThat(missing.version()).isEqualTo(new Version.Known("3.3.5", "parent of pom.xml"));
        assertUnknown("lib", Version.Reason.NOT_DECLARED);
    }

    @Test
    void parentWithDifferentVersionIsNotUsed() throws IOException {
        write("parent/pom.xml", "<project><groupId>g</groupId><artifactId>parent</artifactId><version>9</version>"
                + managed(dependency("lib", "2")) + "</project>");
        pom("pom.xml", LOCAL_PARENT + dependencies(dependency("lib", null)));

        assertUnknown("lib", Version.Reason.NOT_DECLARED);
        assertThat(resolver.resolve(project).root().missingParent().orElseThrow().whyNotRead()).contains("different");
    }

    @Test
    void parentLoopIsAnError() throws IOException {
        parentPom("<parent><groupId>g</groupId><artifactId>app</artifactId><version>1</version></parent>");
        pom("pom.xml", LOCAL_PARENT);
        assertError("loop");
    }

    @Test
    void importedBomIsReportedAndNotRead() throws IOException {
        pom("pom.xml", managed("<dependency><groupId>g</groupId><artifactId>bom</artifactId><version>7</version>"
                + "<type>pom</type><scope>import</scope></dependency>", dependency("known", "1"))
                + dependencies(dependency("lib", null), dependency("known", null)));

        assertUnknown("lib", Version.Reason.NOT_DECLARED);
        assertKnown("known", "1", "dependency management in pom.xml");
        assertThat(resolver.resolve(project).root().importedBoms()).singleElement()
                .satisfies(bom -> assertThat(bom.version()).isEqualTo(new Version.Known("7", "import in pom.xml")));
    }

    @Test
    void listsProfilesWithoutApplyingThem() throws IOException {
        pom("pom.xml", "<modules><module>core</module></modules><profiles><profile><id>dev</id>"
                + dependencies(dependency("lib", "1")) + "</profile></profiles>");

        PomReport report = resolver.resolve(project).root();
        assertThat(report.modules()).containsExactly("core");
        assertThat(report.profilesNotApplied()).containsExactly("dev");
        assertThat(report.dependencies()).isEmpty();
    }

    // Modules

    @Test
    void readsModulesInsideModules() throws IOException {
        pom("pom.xml", modules("web") + managed(dependency("lib", "2")));
        module("web/pom.xml", "app", modules("api") + dependencies(dependency("lib", null)));
        write("web/api/pom.xml", "<project><groupId>g</groupId><artifactId>api</artifactId></project>");

        ProjectReport report = resolver.resolve(project);
        assertThat(report.poms()).extracting(ProjectReport.PomFile::file)
                .containsExactly("pom.xml", "web/pom.xml", "web/api/pom.xml");
        assertThat(report.poms().get(1).report().dependencies()).singleElement().satisfies(d -> assertThat(d.version())
                .isEqualTo(new Version.Known("2", "dependency management in pom.xml")));
        assertThat(report.notRead()).isEmpty();
    }

    @Test
    void modulesOutsideProjectAreNotRead() throws IOException {
        Files.createSymbolicLink(project.resolve("link"), outsideParent());
        pom("pom.xml", modules("../outside", "link", "missing"));

        ProjectReport report = resolver.resolve(project);
        assertThat(report.poms()).hasSize(1);
        assertThat(report.notRead()).extracting(ProjectReport.ModuleNotRead::module)
                .containsExactly("../outside", "link", "missing");
    }

    @Test
    void brokenModuleIsReportedAndOthersAreStillRead() throws IOException {
        pom("pom.xml", modules("bad", "good"));
        write("bad/pom.xml", "<project>");
        module("good/pom.xml", "app", "");

        ProjectReport report = resolver.resolve(project);
        assertThat(report.poms()).extracting(ProjectReport.PomFile::file).containsExactly("pom.xml", "good/pom.xml");
        assertThat(report.notRead()).singleElement()
                .satisfies(m -> assertThat(m.module()).isEqualTo("bad/pom.xml"));
    }

    @Test
    void modulesThatNameEachOtherAreReadOnce() throws IOException {
        pom("pom.xml", modules("web", "web", "."));
        module("web/pom.xml", "app", modules(".."));
        assertThat(resolver.resolve(project).poms()).hasSize(2);
    }

    @Test
    void modulesOverTheLimitAreReported() throws IOException {
        String[] names = new String[PomResolver.MAX_MODULES + 2];
        for (int i = 0; i < names.length; i++) {
            names[i] = "m" + i;
            module(names[i] + "/pom.xml", "app", "");
        }
        pom("pom.xml", modules(names));

        ProjectReport report = resolver.resolve(project);
        assertThat(report.poms()).hasSize(PomResolver.MAX_MODULES + 1);
        assertThat(report.notRead()).hasSize(2);
    }

    // Scope

    @Test
    void readsScopeFromDependencyThenDependencyManagement() throws IOException {
        String managedTest = dependency("lib", "1").replace("</dependency>", "<scope>test</scope></dependency>");
        pom("pom.xml", managed(managedTest, managedTest.replace("lib", "own"))
                + dependencies(dependency("lib", null), dependency("plain", "1"),
                        dependency("own", null).replace("</dependency>", "<scope>runtime</scope></dependency>")));
        assertThat(resolver.resolve(project).root().dependencies()).extracting(Dependency::scope)
                .containsExactly("test", "", "runtime");
    }

    // Untrusted input

    @Test
    void parentOutsideProjectIsNotUsed() throws IOException {
        outsideParent();
        pom("pom.xml", LOCAL_PARENT.replace("parent/pom.xml", "../outside/pom.xml")
                + dependencies(dependency("lib", null)));
        assertUnknown("lib", Version.Reason.NOT_DECLARED);
    }

    @Test
    void parentReachedThroughSymlinkOutsideProjectIsNotUsed() throws IOException {
        Files.createSymbolicLink(project.resolve("parent"), outsideParent());
        pom("pom.xml", LOCAL_PARENT + dependencies(dependency("lib", null)));
        assertUnknown("lib", Version.Reason.NOT_DECLARED);
    }

    @Test
    void rootPomThatIsSymlinkOutsideProjectIsAnError() throws IOException {
        Files.createSymbolicLink(project.resolve("pom.xml"), outsideParent().resolve("pom.xml"));
        assertError("No pom.xml inside the project folder");
    }

    @Test
    void externalEntityCannotReadFiles() throws IOException {
        Path secret = Files.writeString(temp.resolve("secret.txt"), "TOP-SECRET");
        write("pom.xml", "<!DOCTYPE project [<!ENTITY x SYSTEM \"" + secret.toUri() + "\">]><project>"
                + "<groupId>g</groupId><artifactId>app</artifactId><version>&x;</version></project>");
        assertThatThrownBy(() -> resolver.resolve(project))
                .isInstanceOf(PomException.class)
                .hasMessageNotContaining("TOP-SECRET");
    }

    @Test
    void entitiesThatGrowExponentiallyAreRefused() throws IOException {
        write("pom.xml", "<!DOCTYPE project [<!ENTITY a \"ha\"><!ENTITY b \"&a;&a;&a;&a;&a;\">"
                + "<!ENTITY c \"&b;&b;&b;&b;&b;\">]><project><artifactId>&c;</artifactId></project>");
        assertError("could not be read as a POM");
    }

    @Test
    void deeplyNestedPluginSettingsAreHandled() throws IOException {
        pom("pom.xml", "<build><plugins><plugin><artifactId>maven-compiler-plugin</artifactId><configuration>"
                + "<compilerArgs>" + "<a>".repeat(50_000) + "</a>".repeat(50_000)
                + "</compilerArgs></configuration></plugin></plugins></build>" + dependencies(dependency("lib", "1")));
        assertKnown("lib", "1", "dependency in pom.xml");
    }

    @Test
    void externalDtdIsNeverRequested() throws IOException {
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        try {
            write("pom.xml", "<!DOCTYPE project SYSTEM \"http://localhost:" + server.getAddress().getPort()
                    + "/x.dtd\"><project><artifactId>app</artifactId></project>");
            assertThat(resolver.resolve(project).root().artifactId()).isEqualTo("app");
            assertThat(requests).hasValue(0);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void neverRunsTheProjectsMavenWrapper() throws IOException {
        Path marker = project.resolve("ran");
        Path wrapper = write("mvnw", "#!/bin/sh\ntouch '" + marker + "'\n");
        assertThat(wrapper.toFile().setExecutable(true)).isTrue();
        pom("pom.xml", dependencies(dependency("lib", null)));

        resolver.resolve(project);
        assertThat(marker).doesNotExist();
    }

    // Files we refuse

    @Test
    void brokenXmlIsAnErrorWithLineNumber() throws IOException {
        write("pom.xml", "<project>\n<artifactId>app</project>");
        assertError("line 2");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "", "<html/>", "<project/>",
        "<project><artifactId>a</artifactId><artifactId>b</artifactId></project>",
        "<project><artifactId>a</artifactId><dependencies><dependency/></dependencies></project>"})
    void invalidPomIsAnError(String content) throws IOException {
        write("pom.xml", content);
        assertError("pom.xml");
    }

    @Test
    void deeplyNestedXmlIsAnError() throws IOException {
        write("pom.xml", "<project><artifactId>" + "<a>".repeat(50_000) + "</a>".repeat(50_000)
                + "</artifactId></project>");
        assertError("could not be read as a POM");
    }

    @Test
    void largeFileIsAnError() throws IOException {
        write("pom.xml", "<project><artifactId>app</artifactId></project>" + " ".repeat(ProjectFiles.MAX_BYTES));
        assertError("larger than 1 MB");
    }

    @Test
    void unknownTagIsIgnored() throws IOException {
        pom("pom.xml", "<newTag/>" + dependencies(dependency("lib", "1")));
        assertKnown("lib", "1", "dependency in pom.xml");
    }

    @Test
    void missingPomIsAnError() {
        assertError("No pom.xml");
    }

    // Helpers

    private Path write(String path, String content) throws IOException {
        Path file = project.resolve(path);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, content);
    }

    private void pom(String path, String body) throws IOException {
        write(path, "<project xmlns=\"http://maven.apache.org/POM/4.0.0\"><groupId>g</groupId>"
                + "<artifactId>app</artifactId><version>1</version>" + body + "</project>");
    }

    private void parentPom(String body) throws IOException {
        write("parent/pom.xml", "<project><groupId>g</groupId><artifactId>parent</artifactId><version>1</version>"
                + body + "</project>");
    }

    private void module(String path, String parent, String body) throws IOException {
        write(path, "<project><parent><groupId>g</groupId><artifactId>" + parent + "</artifactId>"
                + "<version>1</version></parent><artifactId>module</artifactId>" + body + "</project>");
    }

    private static String modules(String... names) {
        return "<modules><module>" + String.join("</module><module>", names) + "</module></modules>";
    }

    private Path outsideParent() throws IOException {
        Path outside = Files.createDirectory(temp.resolve("outside"));
        Files.writeString(outside.resolve("pom.xml"), "<project><groupId>g</groupId><artifactId>parent</artifactId>"
                + "<version>1</version>" + managed(dependency("lib", "2")) + "</project>");
        return outside;
    }

    private static String dependency(String artifactId, String version) {
        return "<dependency><groupId>g</groupId><artifactId>" + artifactId + "</artifactId>"
                + (version == null ? "" : "<version>" + version + "</version>") + "</dependency>";
    }

    private static String dependencies(String... entries) {
        return "<dependencies>" + String.join("", entries) + "</dependencies>";
    }

    private static String managed(String... entries) {
        return "<dependencyManagement>" + dependencies(entries) + "</dependencyManagement>";
    }

    private Version versionOf(String artifactId) {
        return resolver.resolve(project).root().dependencies().stream()
                .filter(d -> d.artifactId().equals(artifactId)).findFirst().orElseThrow().version();
    }

    private void assertKnown(String artifactId, String version, String source) {
        assertThat(versionOf(artifactId)).isEqualTo(new Version.Known(version, source));
    }

    private void assertUnknown(String artifactId, Version.Reason reason) {
        assertThat(versionOf(artifactId)).isInstanceOfSatisfying(Version.Unknown.class,
                unknown -> assertThat(unknown.reason()).isEqualTo(reason));
    }

    private void assertError(String message) {
        assertThatThrownBy(() -> resolver.resolve(project))
                .isInstanceOf(PomException.class).hasMessageContaining(message);
    }
}
