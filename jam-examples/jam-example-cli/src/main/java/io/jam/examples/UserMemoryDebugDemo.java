package io.jam.examples;

import io.jam.agent.AgentResponse;
import io.jam.bootstrap.JamApplication;
import io.jam.bootstrap.JamBootstrap;
import io.jam.config.ConfigLoader;
import io.jam.config.JamConfig;

import java.util.List;

/**
 * Runs alice and bob through a full write→read→isolate cycle with debug logging enabled,
 * so the scope propagation chain is visible in console output.
 *
 * <p>Run with:
 * <pre>
 * mvn -q -pl jam-examples/jam-example-cli -am compile exec:java \
 *   -Dexec.mainClass=io.jam.examples.UserMemoryDebugDemo \
 *   -Dexec.classpathScope=runtime \
 *   -Dorg.slf4j.simpleLogger.defaultLogLevel=debug
 * </pre>
 */
public class UserMemoryDebugDemo {

    public static void main(String[] args) throws Exception {
        JamConfig config = ConfigLoader.loadFromClasspath("application.yaml");

        try (JamApplication application = JamBootstrap.start(config)) {
            System.out.println("=== 1. Alice writes a fact ===");
            AgentResponse r1 = application.chat("alice-s1", "记住我喜欢深色主题", List.of(), "alice");
            System.out.println("  -> " + r1.content());

            System.out.println("\n=== 2. Bob writes a different fact ===");
            AgentResponse r2 = application.chat("bob-s1", "记住我喜欢浅色主题", List.of(), "bob");
            System.out.println("  -> " + r2.content());

            System.out.println("\n=== 3. Alice recalls — should see '深色主题' only ===");
            AgentResponse r3 = application.chat("alice-s1", "回忆备注", List.of(), "alice");
            System.out.println("  -> " + r3.content());

            System.out.println("\n=== 4. Bob recalls — should see '浅色主题' only ===");
            AgentResponse r4 = application.chat("bob-s1", "回忆备注", List.of(), "bob");
            System.out.println("  -> " + r4.content());

            System.out.println("\n=== 5. No userId — shared scope, should NOT see alice/bob facts ===");
            AgentResponse r5 = application.chat("shared-s1", "回忆备注", List.of(), "");
            System.out.println("  -> " + r5.content());

            System.out.println("\n=== Done ===");
        }
    }
}
