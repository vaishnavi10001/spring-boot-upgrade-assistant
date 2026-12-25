package io.github.vaishnavi10001.upgradeassistant.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.vaishnavi10001.upgradeassistant.pom.PomException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AllowedFolderTests {

    @TempDir
    Path temp;
    private Path shop;
    private AllowedFolder allowed;

    @BeforeEach
    void createFolders() throws IOException {
        shop = Files.createDirectories(temp.resolve("projects/shop")).toRealPath();
        Files.createDirectories(temp.resolve("projects-private"));
        allowed = new AllowedFolder(temp.resolve("projects").toString());
    }

    @Test
    void acceptsRelativeAndFullPathsInside() {
        assertThat(allowed.project("shop")).isEqualTo(shop);
        assertThat(allowed.project(shop.toString())).isEqualTo(shop);
    }

    @Test
    void refusesPathsOutside() {
        assertRefused("../projects-private");
        assertRefused("shop/../../projects-private");
        assertRefused(temp.resolve("projects-private").toString());
        assertRefused("/");
    }

    @Test
    void refusesSymlinkThatLeadsOutside() throws IOException {
        Files.createSymbolicLink(temp.resolve("projects/link"), temp.resolve("projects-private"));
        assertRefused("link");
    }

    @Test
    void refusesMissingFoldersFilesAndInvalidPaths() throws IOException {
        Files.createFile(temp.resolve("projects/file"));
        assertRefused("missing");
        assertRefused("file");
        assertRefused("bad\0path");
    }

    @Test
    void mustBeSetToAnExistingFolder() {
        assertThatThrownBy(() -> new AllowedFolder("")).hasMessageContaining("--upgrade-assistant.allowed-folder");
        assertThatThrownBy(() -> new AllowedFolder("/no/such/folder")).hasMessageContaining("does not exist");
    }

    private void assertRefused(String path) {
        assertThatThrownBy(() -> allowed.project(path)).isInstanceOf(PomException.class)
                .hasMessageStartingWith("No such project folder inside the allowed folder");
    }
}
