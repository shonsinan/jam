package io.jam.examples;

import io.jam.agent.AgentResponse;
import io.jam.bootstrap.JamApplication;
import io.jam.bootstrap.JamBootstrap;
import io.jam.config.ConfigLoader;
import io.jam.config.JamConfig;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that two users (alice and bob) have isolated long-term memory: facts written by alice
 * are invisible to bob and vice versa. The test exercises the full scope-propagation path:
 *
 * <pre>
 *   JamApplication.chat(sessionId, input, features, userId)
 *     -> AgentRequest.userId
 *     -> DefaultAgentRuntime.effectiveScope(userId) = "user-alice"
 *     -> renderResident("user-alice", budget)
 *     -> ExecutionContext(memoryScope="user-alice")
 *     -> DefaultActionExecutor -> ToolContext(memoryScope="user-alice")
 *     -> MemoryToolProvider.resolveScope -> store.writeFact / store.searchFacts
 * </pre>
 *
 * <p>SLF4J logs in {@code InMemoryMemoryStore} emit the scope on every write/search/render call,
 * so running this test with logging enabled shows exactly which scope each operation used.
 */
class UserMemoryIsolationTest {

    @Test
    void aliceAndBobHaveIsolatedMemory() {
        JamConfig config = testConfig();

        try (JamApplication application = JamBootstrap.start(config)) {
            // Alice writes a fact: "记住我喜欢深色主题"
            AgentResponse aliceWrite = application.chat(
                    "alice-session", "记住我喜欢深色主题", List.of(), "alice");
            assertTrue(aliceWrite.content().contains("memory_write"),
                    "alice's write should trigger memory_write tool, got: " + aliceWrite.content());

            // Bob writes a different fact with the same attribute: "记住我喜欢浅色主题"
            AgentResponse bobWrite = application.chat(
                    "bob-session", "记住我喜欢浅色主题", List.of(), "bob");
            assertTrue(bobWrite.content().contains("memory_write"),
                    "bob's write should trigger memory_write tool, got: " + bobWrite.content());

            // Alice recalls: should see "深色主题", NOT "浅色主题"
            AgentResponse aliceRecall = application.chat(
                    "alice-session", "回忆我的备注", List.of(), "alice");
            String aliceMemory = aliceRecall.content();
            assertTrue(aliceMemory.contains("深色主题"),
                    "alice should recall her own fact '深色主题', got: " + aliceMemory);
            assertFalse(aliceMemory.contains("浅色主题"),
                    "alice must NOT see bob's fact '浅色主题', got: " + aliceMemory);

            // Bob recalls: should see "浅色主题", NOT "深色主题"
            AgentResponse bobRecall = application.chat(
                    "bob-session", "回忆我的备注", List.of(), "bob");
            String bobMemory = bobRecall.content();
            assertTrue(bobMemory.contains("浅色主题"),
                    "bob should recall his own fact '浅色主题', got: " + bobMemory);
            assertFalse(bobMemory.contains("深色主题"),
                    "bob must NOT see alice's fact '深色主题', got: " + bobMemory);
        }
    }

    @Test
    void blankUserIdSharesMemoryAcrossSessions() {
        JamConfig config = testConfig();

        try (JamApplication application = JamBootstrap.start(config)) {
            // Write with no userId (shared scope "default")
            AgentResponse write = application.chat(
                    "shared-session-1", "记住我喜欢Java", List.of(), "");
            assertTrue(write.content().contains("memory_write"),
                    "shared write should trigger memory_write, got: " + write.content());

            // Read from a different session, still no userId
            AgentResponse recall = application.chat(
                    "shared-session-2", "回忆我的备注", List.of(), "");
            assertTrue(recall.content().contains("Java"),
                    "shared scope should be visible across sessions, got: " + recall.content());
        }
    }

    @Test
    void residentBlockIsUserScoped() {
        JamConfig config = testConfig();

        try (JamApplication application = JamBootstrap.start(config)) {
            // Alice writes an always-needed fact
            application.chat("alice-rb", "记住我喜欢深色主题", List.of(), "alice");
            // Bob writes a different always-needed fact
            application.chat("bob-rb", "记住我喜欢浅色主题", List.of(), "bob");

            // When alice searches memory, the results should only contain her facts, not bob's.
            AgentResponse aliceCheck = application.chat(
                    "alice-rb", "回忆备注", List.of(), "alice");
            assertFalse(aliceCheck.content().contains("浅色主题"),
                    "alice's memory search must not contain bob's data, got: "
                            + aliceCheck.content());
        }
    }

    /** Deterministic offline config; production application.yaml keeps its real model settings. */
    private static JamConfig testConfig() {
        JamConfig config = ConfigLoader.loadFromClasspath("application.yaml");
        var agent = config.agent.defaultAgent;
        agent.model.provider = "mock";
        agent.model.name = "mock-echo";
        agent.model.baseUrl = "";
        agent.model.apiKey = "";
        agent.models.clear();
        agent.routing.mode = "fixed";
        config.ui.type = "none";
        return config;
    }
}
