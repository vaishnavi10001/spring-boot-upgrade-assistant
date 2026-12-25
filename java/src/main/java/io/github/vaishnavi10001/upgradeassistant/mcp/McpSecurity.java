package io.github.vaishnavi10001.upgradeassistant.mcp;

import io.modelcontextprotocol.server.transport.DefaultServerTransportSecurityValidator;
import java.util.List;
import org.springframework.ai.mcp.customizer.McpServerCustomizer;
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStreamableServerTransportProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Stops web pages open in a browser on this computer from calling the server. */
@Configuration
class McpSecurity {

    @Bean
    McpServerCustomizer<WebMvcStreamableServerTransportProvider.Builder> refuseWebsites(
            @Value("${upgrade-assistant.allowed-hosts}") List<String> allowedHosts) {
        // Browsers add an Origin header to these requests. No origin is allowed, so all are refused.
        // The host check covers sites that point their own domain name at this computer.
        var validator = DefaultServerTransportSecurityValidator.builder().allowedHosts(allowedHosts).build();
        return transport -> transport.securityValidator(validator);
    }
}
