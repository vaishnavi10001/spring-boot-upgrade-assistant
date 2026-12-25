package io.github.vaishnavi10001.upgradeassistant;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "upgrade-assistant.allowed-folder=.")
class UpgradeAssistantApplicationTests {

    /** Fails if the Spring application context cannot start. */
    @Test
    void contextLoads() {
    }
}
