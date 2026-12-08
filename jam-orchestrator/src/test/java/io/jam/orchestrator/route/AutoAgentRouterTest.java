package io.jam.orchestrator.route;

import io.jam.llm.ChatModel;
import io.jam.llm.ChatResponse;
import io.jam.llm.ModelOptions;
import io.jam.llm.ModelProfile;
import io.jam.llm.ModelTags;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class AutoAgentRouterTest {

    private static final ModelOptions OPTIONS =
            new ModelOptions("mock", "mock-echo", 0.2, 2048, "", "");

    private final AutoAgentRouter router = new AutoAgentRouter();
    private final ChatModel standardModel = label("standard");
    private final ChatModel deepModel = label("deep");
    private final Map<String, ChatModel> models = models();

    @Test
    void toolTasksPreferReasoningProfiles() {
        Map<String, ModelProfile> profiles = profiles(
                profile("standard", 0, 8192, ModelTags.FAST, ModelTags.CHEAP),
                profile("deep", 0, 32000, ModelTags.REASONING, ModelTags.TOOL_USE));

        RoutedModel routed = router.route(context("TOOL_TASK", 100, profiles));

        assertEquals("deep", routed.id());
        assertSame(deepModel, routed.model());
    }

    @Test
    void simpleTurnsPreferFastProfiles() {
        Map<String, ModelProfile> profiles = profiles(
                profile("standard", 0, 8192, ModelTags.FAST, ModelTags.CHEAP),
                profile("deep", 0, 32000, ModelTags.REASONING, ModelTags.TOOL_USE));

        RoutedModel routed = router.route(context("QUESTION", 100, profiles));

        assertEquals("standard", routed.id());
    }

    @Test
    void longInputsFavorLongContextProfiles() {
        Map<String, ModelProfile> profiles = profiles(
                profile("standard", 0, 8192, ModelTags.FAST),
                profile("long", 0, 128000, ModelTags.LONG_CONTEXT));

        RoutedModel routed = router.route(context("QUESTION", 6000, profiles));

        assertEquals("long", routed.id());
    }

    @Test
    void profilesTooSmallForTheContextAreExcluded() {
        Map<String, ModelProfile> profiles = profiles(
                profile("standard", 0, 8192, ModelTags.FAST),
                profile("deep", 50, 1000, ModelTags.REASONING, ModelTags.TOOL_USE));

        RoutedModel routed = router.route(context("TOOL_TASK", 2000, profiles));

        assertEquals("standard", routed.id());
    }

    @Test
    void fallsBackWhenNoProfileFits() {
        Map<String, ModelProfile> profiles = profiles(
                profile("small", 0, 100, ModelTags.FAST),
                profile("tiny", 0, 50, ModelTags.REASONING));

        RoutedModel routed = router.route(new RoutingContext("s1", OPTIONS, models,
                profiles, "input", "TOOL_TASK", 900, 4000, "small"));

        assertEquals("small", routed.id());
    }

    @Test
    void usesDefaultProviderWhenNoProfilesAreConfigured() {
        RoutedModel routed = router.route(
                new RoutingContext("s1", OPTIONS, Map.of("mock", standardModel)));

        assertSame(standardModel, routed.model());
        assertEquals("mock", routed.id());
    }

    @Test
    void higherPriorityBreaksTagTies() {
        Map<String, ModelProfile> profiles = profiles(
                profile("standard", 0, 8192, ModelTags.FAST),
                profile("premium", 5, 8192, ModelTags.FAST));

        RoutedModel routed = router.route(context("QUESTION", 100, profiles));

        assertEquals("premium", routed.id());
    }

    private RoutingContext context(String intent, int tokens, Map<String, ModelProfile> profiles) {
        return new RoutingContext("s1", OPTIONS, models, profiles, "input", intent, tokens, 4000, "");
    }

    private ModelProfile profile(String id, int priority, int contextWindow, String... tags) {
        return new ModelProfile(id, OPTIONS, Set.of(tags), contextWindow, priority);
    }

    private Map<String, ModelProfile> profiles(ModelProfile... entries) {
        Map<String, ModelProfile> profiles = new LinkedHashMap<>();
        for (ModelProfile profile : entries) {
            profiles.put(profile.id(), profile);
        }
        return profiles;
    }

    private Map<String, ChatModel> models() {
        Map<String, ChatModel> map = new LinkedHashMap<>();
        map.put("standard", standardModel);
        map.put("deep", deepModel);
        map.put("long", standardModel);
        map.put("small", standardModel);
        map.put("tiny", standardModel);
        map.put("premium", standardModel);
        map.put("mock", standardModel);
        return map;
    }

    private ChatModel label(String label) {
        return request -> ChatResponse.text(label);
    }
}
