package io.jam.tool;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ToolEngineeringTest {

    @Test
    void sixSectionDescriptionRendersAndRejectsTwoSources() {
        ToolDescription template = new ToolDescription(
                "发送邮件", "正式通知", "聊天消息改用消息工具", "to 为地址", "返回邮件 id", "地址无效时报错");
        ToolDescriptor descriptor = ToolDescriptor.structured(
                "send_email", template, "{\"type\":\"object\"}", ToolPermission.WRITE, true);

        assertTrue(descriptor.description().contains("Purpose: 发送邮件"));
        assertTrue(descriptor.description().contains("When not to use: 聊天消息改用消息工具"));
        assertTrue(descriptor.description().contains("Errors: 地址无效时报错"));
        assertThrows(IllegalArgumentException.class, () -> new ToolDescriptor(
                "send_email", "手写描述", "{}", template, ToolPermission.WRITE, true));
    }

    @Test
    void invalidTypesEnumsAndExtraFieldsAreCorrectableWithoutCallingBusinessCode() {
        String schema = """
                {"type":"object","properties":{
                  "scope":{"type":"string","enum":["site","group"]},
                  "days":{"type":"integer","default":7}
                },"required":["scope"],"additionalProperties":false}
                """;
        StubTool tool = new StubTool(ToolDescriptor.of("announce", "publish", schema));
        DefaultToolInvoker invoker = invoker(tool);

        ToolResult wrongType = invoker.invoke("announce",
                Map.of("scope", "site", "days", "7"), ToolContext.of("s"));
        assertFalse(wrongType.success());
        assertTrue(wrongType.suggestion().contains("$.days"));
        assertTrue(wrongType.suggestion().contains("integer"));
        assertEquals(0, tool.calls.get());

        ToolResult fixed = invoker.invoke("announce",
                Map.of("scope", "site", "days", 7), ToolContext.of("s"));
        assertTrue(fixed.success());
        assertEquals(1, tool.calls.get());

        ToolResult defaulted = invoker.invoke("announce", Map.of("scope", "group"), ToolContext.of("s"));
        assertTrue(defaulted.success());
        assertTrue(defaulted.content().contains("days=7"));

        ToolResult extra = invoker.invoke("announce",
                Map.of("scope", "site", "unexpected", true), ToolContext.of("s"));
        assertFalse(extra.success());
        assertTrue(extra.suggestion().contains("移除额外参数"));

        ToolResult badEnum = invoker.invoke("announce", Map.of("scope", "everyone"), ToolContext.of("s"));
        assertFalse(badEnum.success());
        assertTrue(badEnum.suggestion().contains("site"));
        assertEquals(2, tool.calls.get(), "three invalid calls must not execute business code");
    }

    @Test
    void oneOfRejectsBothAndNeitherButAcceptsExactlyOneLocator() {
        String schema = """
                {"type":"object","properties":{
                  "refundId":{"type":"string"},
                  "orderId":{"type":"string"}
                },"oneOf":[{"required":["refundId"]},{"required":["orderId"]}]}
                """;
        StubTool tool = new StubTool(ToolDescriptor.of("refund_lookup", "lookup", schema));
        DefaultToolInvoker invoker = invoker(tool);

        ToolResult both = invoker.invoke("refund_lookup",
                Map.of("refundId", "r1", "orderId", "o1"), ToolContext.of("s"));
        ToolResult neither = invoker.invoke("refund_lookup", Map.of(), ToolContext.of("s"));
        ToolResult corrected = invoker.invoke("refund_lookup", Map.of("refundId", "r1"), ToolContext.of("s"));

        assertFalse(both.success());
        assertFalse(neither.success());
        assertTrue(both.suggestion().contains("只能提供一个分支"));
        assertTrue(corrected.success());
        assertEquals(1, tool.calls.get());
        assertThrows(IllegalArgumentException.class, () -> invoker(new StubTool(
                ToolDescriptor.of("bad", "bad",
                        "{\"type\":\"object\",\"properties\":{\"optional\":{\"type\":\"string\"}}}")))
                .describe());
    }

    @Test
    void permissionMatrixBlocksEveryEscalation() {
        for (ToolPermission grant : ToolPermission.values()) {
            for (ToolPermission required : ToolPermission.values()) {
                StubTool tool = new StubTool(ToolDescriptor.of(required.id(), required.id(),
                        "{\"type\":\"object\"}", required, required != ToolPermission.READ));
                DefaultToolInvoker invoker = invoker(tool);
                ToolResult result = invoker.invoke(required.id(), Map.of(), ToolContext.of("s", grant));
                assertEquals(grant.allows(required), result.success(), grant + " -> " + required);
                if (!grant.allows(required)) {
                    assertEquals(0, tool.calls.get());
                    assertTrue(result.suggestion().contains("tool-permission"));
                    assertTrue(result.detail().contains("required=" + required.id()));
                }
            }
        }

        StubTool write = new StubTool(ToolDescriptor.of("write", "write", "{}",
                ToolPermission.WRITE, false));
        assertThrows(IllegalArgumentException.class, () -> invoker(write).describe());
    }

    @Test
    void sameIdempotencyKeyExecutesOnlyOncePerToolAndSession() {
        StubTool tool = new StubTool(ToolDescriptor.of("archive", "archive",
                "{\"type\":\"object\",\"properties\":{\"idempotencyKey\":{\"type\":\"string\"}}}",
                ToolPermission.WRITE, true));
        DefaultToolInvoker invoker = invoker(tool);
        Map<String, Object> arguments = Map.of("idempotencyKey", "request-42");

        ToolResult first = invoker.invoke("archive", arguments, ToolContext.of("s1", ToolPermission.WRITE));
        ToolResult duplicate = invoker.invoke("archive", arguments, ToolContext.of("s1", ToolPermission.WRITE));
        ToolResult newSession = invoker.invoke("archive", arguments, ToolContext.of("s2", ToolPermission.WRITE));

        assertTrue(first.success());
        assertSame(first, duplicate, "duplicate should return the original result instance");
        assertEquals(2, tool.calls.get(), "one execution in s1 and one in s2");
        assertTrue(newSession.content().startsWith("call=2"));

        ToolResult noKey = invoker.invoke("archive", Map.of(), ToolContext.of("s1", ToolPermission.WRITE));
        assertTrue(noKey.success(), "a missing key is valid input but deliberately not deduplicated");
        assertEquals(3, tool.calls.get());
        assertFalse(tool.seenArguments.get(0).containsKey("idempotencyKey"),
                "invocation envelope must not leak into business arguments");
    }

    private static DefaultToolInvoker invoker(Tool... tools) {
        List<Tool> list = List.of(tools);
        DefaultToolInvoker invoker = new DefaultToolInvoker();
        invoker.setToolProviders(List.of(new ToolProvider() {
            @Override
            public String name() {
                return "test";
            }

            @Override
            public List<Tool> tools() {
                return list;
            }
        }));
        return invoker;
    }

    private static final class StubTool implements Tool {
        private final ToolDescriptor descriptor;
        private final AtomicInteger calls = new AtomicInteger();
        private final List<Map<String, Object>> seenArguments = new ArrayList<>();

        private StubTool(ToolDescriptor descriptor) {
            this.descriptor = descriptor;
        }

        @Override
        public ToolDescriptor descriptor() {
            return descriptor;
        }

        @Override
        public ToolResult call(ToolCall call, ToolContext context) {
            int sequence = calls.incrementAndGet();
            seenArguments.add(call.arguments());
            return ToolResult.ok("call=" + sequence + "; args=" + call.arguments());
        }
    }
}
