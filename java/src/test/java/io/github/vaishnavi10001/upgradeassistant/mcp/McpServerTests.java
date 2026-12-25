package io.github.vaishnavi10001.upgradeassistant.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Starts the real server and talks to it with a real MCP client. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class McpServerTests {

    @TempDir
    static Path temp;

    @LocalServerPort
    int port;
    private McpSyncClient client;

    @DynamicPropertySource
    static void allowedFolder(DynamicPropertyRegistry registry) {
        registry.add("upgrade-assistant.allowed-folder", () -> temp.resolve("projects").toString());
    }

    @BeforeAll
    static void createProjects() throws IOException {
        String parent = "<parent><groupId>org.springframework.boot</groupId>"
                + "<artifactId>spring-boot-starter-parent</artifactId><version>3.3.5</version></parent>";
        String pom = "<project>" + parent + "<groupId>g</groupId><artifactId>shop</artifactId>";
        Files.createDirectories(temp.resolve("projects/shop/web"));
        Files.createDirectories(temp.resolve("private"));
        Files.writeString(temp.resolve("projects/shop/pom.xml"), pom + "<modules><module>web</module></modules></project>");
        Files.writeString(temp.resolve("projects/shop/web/pom.xml"), "<project><parent><groupId>g</groupId>"
                + "<artifactId>shop</artifactId><version>3.3.5</version></parent><artifactId>web</artifactId>"
                + "<dependencies><dependency><groupId>com.h2database</groupId><artifactId>h2</artifactId>"
                + "<scope>test</scope></dependency></dependencies></project>");
        Files.writeString(temp.resolve("private/pom.xml"), pom + "</project>");
    }

    @BeforeEach
    void connect() {
        client = McpClient.sync(HttpClientStreamableHttpTransport.builder("http://localhost:" + port).build()).build();
        client.initialize();
    }

    @AfterEach
    void disconnect() {
        client.closeGracefully();
    }

    @Test
    void clientCanListBothTools() {
        assertThat(client.listTools().tools()).extracting(McpSchema.Tool::name)
                .containsExactlyInAnyOrder("read_dependencies", "get_version_gaps");
        assertThat(client.listTools().tools()).allSatisfy(tool -> {
            assertThat(tool.description()).isNotBlank();
            assertThat(tool.inputSchema()).containsEntry("required", List.of("projectPath"));
            assertThat(tool.annotations().readOnlyHint()).isTrue();
        });
    }

    @Test
    void readDependenciesReturnsEveryModule() {
        JsonNode result = json(call("read_dependencies", "shop"));
        assertThat(result.at("/poms/1/file").asString()).isEqualTo("web/pom.xml");
        assertThat(result.at("/poms/1/report/dependencies/0/artifactId").asString()).isEqualTo("h2");
        assertThat(result.at("/poms/1/report/dependencies/0/version/reason").asString()).isEqualTo("NOT_DECLARED");
    }

    @Test
    void getVersionGapsComparesEveryModule() {
        JsonNode web = json(call("get_version_gaps", "shop")).at("/poms/1/report");
        assertThat(web.at("/currentBoot/value").asString()).isEqualTo("3.3.5");
        assertThat(web.at("/targetBoot").asString()).isEqualTo("4.2.1");
        assertThat(web.at("/java/result").asString()).isEqualTo("OK");
        assertThat(web.at("/gaps/0/current/value").asString()).isEqualTo("2.2.224");
        assertThat(web.at("/gaps/0/target").asString()).isEqualTo("2.5.252");
        assertThat(web.at("/gaps/0/gap").asString()).isEqualTo("MOVES_WITH_BOOT");
        assertThat(web.at("/gaps/0/scope").asString()).isEqualTo("test");
    }

    @ParameterizedTest
    @ValueSource(strings = {"read_dependencies", "get_version_gaps"})
    void pathOutsideTheAllowedFolderIsAnErrorAndTheServerKeepsWorking(String tool) {
        McpSchema.CallToolResult refused = call(tool, "../private");
        assertThat(refused.isError()).isTrue();
        assertThat(text(refused)).contains("No such project folder inside the allowed folder");
        assertThat(call(tool, "shop").isError()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({
        "localhost,    '',                                200",
        "localhost,    'Origin: https://evil.example\r\n', 403",
        "evil.example, '',                                421"})
    void refusesRequestsFromWebsites(String host, String extraHeader, int status) throws IOException {
        String body = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":"
                + "\"2025-06-18\",\"capabilities\":{},\"clientInfo\":{\"name\":\"test\",\"version\":\"1\"}}}";
        // A plain socket, because Java's HTTP client does not let us change the Host header.
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(10_000);
            socket.getOutputStream().write(("POST /mcp HTTP/1.1\r\nHost: " + host + ":" + port + "\r\n" + extraHeader
                    + "Content-Type: application/json\r\nAccept: application/json, text/event-stream\r\n"
                    + "Connection: close\r\nContent-Length: " + body.length() + "\r\n\r\n" + body)
                    .getBytes(StandardCharsets.US_ASCII));
            byte[] statusLine = socket.getInputStream().readNBytes("HTTP/1.1 200".length());
            assertThat(new String(statusLine, StandardCharsets.US_ASCII)).isEqualTo("HTTP/1.1 " + status);
        }
    }

    private McpSchema.CallToolResult call(String tool, String path) {
        return client.callTool(McpSchema.CallToolRequest.builder(tool).arguments(Map.of("projectPath", path)).build());
    }

    private static String text(McpSchema.CallToolResult result) {
        return ((McpSchema.TextContent) result.content().getFirst()).text();
    }

    private static JsonNode json(McpSchema.CallToolResult result) {
        assertThat(result.isError()).isFalse();
        return JsonMapper.shared().readTree(text(result));
    }
}
