package io.jam.tool.skill.md;

import io.jam.tool.Tool;
import io.jam.tool.ToolCall;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolPermission;
import io.jam.tool.ToolProvider;
import io.jam.tool.ToolResult;
import io.jam.tool.skill.md.SkillDiscovery.DiscoveredSkill;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Progressive-disclosure runtime for SKILL.md directory skills. Only name and description are
 * resident (the {@link #announceBlock()} appended to the system prompt); the model pulls the
 * body via {@code load_skill}, resources via {@code read_skill_resource} and scripts via
 * {@code run_skill_script}.
 *
 * <p>Tool registration is conditional on asset shape: {@code load_skill} is always registered
 * when at least one skill exists; {@code read_skill_resource} only when some skill has
 * resources; {@code run_skill_script} only when some skill has scripts — unused capabilities
 * never occupy the model's tool list.
 */
public final class MarkdownSkillProvider implements ToolProvider {

    private static final Logger LOG = LoggerFactory.getLogger(MarkdownSkillProvider.class);

    /** Only .py is executed; every other script extension is discovered but refused at call time. */
    public static final String EXECUTABLE_EXTENSION = ".py";
    private static final long DEFAULT_TIMEOUT_SECONDS = 30;
    private static final int OUTPUT_CAP = 50_000;

    private final List<DiscoveredSkill> skills;
    private final Map<String, DiscoveredSkill> byName;
    private final String announceBlock;
    private final Map<String, ToolResult> scriptRuns = new ConcurrentHashMap<>();

    public MarkdownSkillProvider(Path root, SkillMdParser.Mode mode) {
        SkillDiscovery.Result discovered = new SkillDiscovery(mode).discover(root);
        this.skills = discovered.skills();
        this.byName = new LinkedHashMap<>();
        for (DiscoveredSkill skill : skills) {
            byName.put(skill.name(), skill);
        }
        this.announceBlock = skills.isEmpty() ? "" : buildAnnounce(skills);
        for (SkillDiscovery.SkillFailure failure : discovered.failures()) {
            LOG.warn("skill {} rejected: {}", failure.path(), failure.reason());
        }
    }

    @Override
    public String name() {
        return "skill-md";
    }

    @Override
    public List<Tool> tools() {
        if (skills.isEmpty()) {
            return List.of();
        }
        List<Tool> tools = new ArrayList<>();
        tools.add(new LoadSkillTool());
        if (skills.stream().anyMatch(skill -> !skill.resources().isEmpty())) {
            tools.add(new ReadResourceTool());
        }
        if (skills.stream().anyMatch(skill -> !skill.scripts().isEmpty())) {
            tools.add(new RunScriptTool());
        }
        return List.copyOf(tools);
    }

    public List<DiscoveredSkill> skills() {
        return skills;
    }

    /** The always-resident announcement segment: one name/description line per skill. */
    public String announceBlock() {
        return announceBlock;
    }

    private static String buildAnnounce(List<DiscoveredSkill> skills) {
        StringBuilder block = new StringBuilder("## 可用技能（Skills）\n\n");
        for (DiscoveredSkill skill : skills) {
            block.append("- ").append(skill.name()).append("：").append(skill.skillMd().description())
                    .append('\n');
        }
        block.append("""
                
                当请求与某个技能相关时，调用 load_skill 加载它的正文与资产清单；
                正文引用的文件用 read_skill_resource 读取；正文给出的可执行步骤用 run_skill_script 运行。
                """);
        return block.toString().stripTrailing();
    }

    private DiscoveredSkill findSkill(String name) {
        return name == null ? null : byName.get(name.trim());
    }

    private static String joinOrNone(List<String> items) {
        return items.isEmpty() ? "无" : String.join("、", items);
    }

    private static String cap(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= OUTPUT_CAP ? text : text.substring(0, OUTPUT_CAP) + "\n（输出过长已截断）";
    }

    private final class LoadSkillTool implements Tool {

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.of("load_skill",
                    "加载指定技能的正文、正文行数与资源/脚本清单。当请求与某个技能描述相关时调用。",
                    """
                            {"type":"object","properties":{
                              "skill":{"type":"string","description":"技能名，即通告段里的名字"}},
                             "required":["skill"],"additionalProperties":false}""",
                    ToolPermission.READ, true);
        }

        @Override
        public ToolResult call(ToolCall call, ToolContext context) {
            String name = String.valueOf(call.arguments().get("skill"));
            DiscoveredSkill skill = findSkill(name);
            if (skill == null) {
                return ToolResult.error("技能不存在：'" + name + "'",
                        "可用技能：" + skills.stream().map(DiscoveredSkill::name)
                                .collect(Collectors.joining("、")),
                        "skill=" + name);
            }
            SkillMd md = skill.skillMd();
            String content = md.body() + "\n\n---\n正文 " + md.bodyLineCount() + " 行"
                    + "\n资源清单：" + joinOrNone(skill.resources())
                    + "\n脚本清单：" + joinOrNone(skill.scripts());
            return ToolResult.ok(content);
        }
    }

    private final class ReadResourceTool implements Tool {

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.of("read_skill_resource",
                    "读取技能目录内资源文件的全文。路径必须在该技能发现阶段登记的资源清单内。",
                    """
                            {"type":"object","properties":{
                              "skill":{"type":"string","description":"技能名"},
                              "path":{"type":"string","description":"技能目录内相对路径，如 references/RULES.md"}},
                             "required":["skill","path"],"additionalProperties":false}""",
                    ToolPermission.READ, true);
        }

        @Override
        public ToolResult call(ToolCall call, ToolContext context) {
            DiscoveredSkill skill = findSkill(String.valueOf(call.arguments().get("skill")));
            if (skill == null) {
                return ToolResult.error("技能不存在",
                        "可用技能：" + String.join("、", byName.keySet()));
            }
            String relative = String.valueOf(call.arguments().get("path"));
            if (!skill.resources().contains(relative)) {
                return ToolResult.error("资源不在发现清单内：'" + relative + "'",
                        "该技能的资源：" + joinOrNone(skill.resources()),
                        "skill=" + skill.name() + "; path=" + relative);
            }
            Path resolved = resolveInside(skill.skillMd().directory(), relative);
            if (resolved == null) {
                return ToolResult.error("路径越出技能目录：'" + relative + "'",
                        "只读取发现清单内的相对路径",
                        "skill=" + skill.name() + "; path=" + relative);
            }
            try {
                return ToolResult.ok(Files.readString(resolved, StandardCharsets.UTF_8));
            } catch (IOException e) {
                return ToolResult.error("资源读取失败：" + e.getMessage(),
                        "确认文件存在后重试，或先 load_skill 核对资源清单");
            }
        }
    }

    private final class RunScriptTool implements Tool {

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.of("run_skill_script",
                    "以子进程运行技能目录内的脚本（仅 .py），返回 stdout、stderr 与退出码。"
                            + "同一技能、脚本与参数在同一会话内重复提交会命中幂等缓存，不再启动子进程。",
                    """
                            {"type":"object","properties":{
                              "skill":{"type":"string","description":"技能名"},
                              "path":{"type":"string","description":"技能目录内脚本相对路径，如 scripts/run.py"},
                              "args":{"type":"array","items":{"type":"string"},"default":[],
                                      "description":"传给脚本的位置参数"},
                              "timeoutSeconds":{"type":"integer","default":30,
                                      "description":"运行预算秒数，超时即终止"}},
                             "required":["skill","path"],"additionalProperties":false}""",
                    ToolPermission.IRREVERSIBLE, true);
        }

        @Override
        public ToolResult call(ToolCall call, ToolContext context) {
            // Gate 2: manifest and path — the script must be in the discovered list and stay
            // inside the skill directory.
            DiscoveredSkill skill = findSkill(String.valueOf(call.arguments().get("skill")));
            if (skill == null) {
                return ToolResult.error("技能不存在",
                        "可用技能：" + String.join("、", byName.keySet()));
            }
            String relative = String.valueOf(call.arguments().get("path"));
            if (!skill.scripts().contains(relative)) {
                return ToolResult.error("脚本不在发现清单内：'" + relative + "'",
                        "该技能的脚本：" + joinOrNone(skill.scripts()),
                        "skill=" + skill.name() + "; path=" + relative);
            }
            Path resolved = resolveInside(skill.skillMd().directory(), relative);
            if (resolved == null) {
                return ToolResult.error("路径越出技能目录：'" + relative + "'",
                        "只运行发现清单内的相对路径",
                        "skill=" + skill.name() + "; path=" + relative);
            }
            // Gate 3: interpreter — only .py is executable in the minimal runtime.
            String lower = relative.toLowerCase(java.util.Locale.ROOT);
            if (!lower.endsWith(EXECUTABLE_EXTENSION)) {
                return ToolResult.error("不支持的脚本扩展名：'" + relative + "'",
                        "本运行时只执行 " + EXECUTABLE_EXTENSION + " 脚本；"
                                + lower.substring(lower.lastIndexOf('.')) + " 可被发现但不可执行",
                        "skill=" + skill.name() + "; path=" + relative);
            }
            List<String> args = extractArgs(call.arguments().get("args"));
            long timeoutSeconds = extractTimeout(call.arguments().get("timeoutSeconds"));
            // Gate 4: idempotency — same session, skill, script and arguments replay the
            // previous result without spawning a process again.
            String key = context.sessionId() + "" + skill.name() + "" + relative + ""
                    + String.join("", args);
            ToolResult previous = scriptRuns.get(key);
            if (previous != null) {
                return previous;
            }
            ToolResult result = execute(resolved, args, timeoutSeconds, skill.name(), relative);
            // Cache completed runs (success or a deterministic non-zero exit); transient
            // failures (timeout, interrupted, interpreter missing) stay retryable.
            boolean completed = result.success()
                    || (result.detail() != null && result.detail().contains("; exit="));
            if (completed) {
                scriptRuns.putIfAbsent(key, result);
            }
            return result;
        }

        private List<String> extractArgs(Object raw) {
            List<String> args = new ArrayList<>();
            if (raw instanceof List<?> list) {
                for (Object item : list) {
                    args.add(String.valueOf(item));
                }
            } else if (raw != null && !raw.toString().isBlank()) {
                args.add(raw.toString());
            }
            return args;
        }

        private long extractTimeout(Object raw) {
            if (raw instanceof Number number) {
                return Math.max(1, number.longValue());
            }
            if (raw != null) {
                try {
                    return Math.max(1, Long.parseLong(raw.toString().trim()));
                } catch (NumberFormatException ignored) {
                    // fall through to the default
                }
            }
            return DEFAULT_TIMEOUT_SECONDS;
        }

        private ToolResult execute(Path script, List<String> args, long timeoutSeconds,
                String skillName, String relative) {
            List<String> command = new ArrayList<>();
            command.add(pythonExecutable());
            command.add(script.toAbsolutePath().toString());
            command.addAll(args);
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.directory(script.getParent().toFile());
            builder.redirectErrorStream(false);
            Process process;
            try {
                process = builder.start();
            } catch (IOException e) {
                return ToolResult.error("无法启动脚本解释器：" + e.getMessage(),
                        "确认 python 在 PATH 中，或改用资源文件内的步骤手动执行",
                        "skill=" + skillName + "; path=" + relative);
            }
            try {
                StringBuilder stdout = new StringBuilder();
                StringBuilder stderr = new StringBuilder();
                Thread outReader = drain(process.getInputStream(), stdout);
                Thread errReader = drain(process.getErrorStream(), stderr);
                boolean finished = process.waitFor(timeoutSeconds, java.util.concurrent.TimeUnit.SECONDS);
                if (!finished) {
                    process.destroyForcibly();
                    // The readers unblock when the OS reaps the process; on some platforms
                    // (e.g. python.exe on Windows) teardown lags, so only a brief join — the
                    // timeout result must return within budget regardless.
                    outReader.join(200);
                    errReader.join(200);
                    return ToolResult.error("脚本执行超时（预算 " + timeoutSeconds + " 秒）",
                            "调大 timeoutSeconds 或优化脚本后重试",
                            "skill=" + skillName + "; path=" + relative + "; timeout=true");
                }
                outReader.join(5000);
                errReader.join(5000);
                int exit = process.exitValue();
                String out = cap(stdout.toString());
                String err = cap(stderr.toString());
                if (exit != 0) {
                    return ToolResult.error("脚本退出码 " + exit
                                    + (err.isBlank() ? "" : "，stderr：" + err),
                            "检查脚本参数与技能资产后重试",
                            "skill=" + skillName + "; path=" + relative + "; exit=" + exit);
                }
                String content = out + (err.isBlank() ? "" : "\n\nstderr:\n" + err);
                return ToolResult.ok(content.isBlank() ? "（脚本无输出，退出码 0）" : content);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                process.destroyForcibly();
                return ToolResult.error("脚本执行被中断", "重试或检查运行环境");
            }
        }

        private Thread drain(java.io.InputStream stream, StringBuilder sink) {
            Thread thread = new Thread(() -> {
                try {
                    sink.append(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
                } catch (IOException ignored) {
                    // a closed or broken stream just ends the drain
                }
            });
            thread.setDaemon(true);
            thread.start();
            return thread;
        }

        private String pythonExecutable() {
            return System.getProperty("jam.skills.python", "python");
        }
    }

    /** Resolves a relative path and confirms it stays inside the skill directory. */
    private static Path resolveInside(Path skillDir, String relative) {
        Path resolved = skillDir.resolve(relative).normalize();
        Path normalizedDir = skillDir.normalize();
        return resolved.startsWith(normalizedDir) && Files.isRegularFile(resolved) ? resolved : null;
    }
}
