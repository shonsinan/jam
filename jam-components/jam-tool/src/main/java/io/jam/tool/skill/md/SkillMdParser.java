package io.jam.tool.skill.md;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Parser for the SKILL.md minimal frontmatter subset: top-level scalars plus one level of
 * nested mapping (metadata).
 *
 * <p>Two modes. {@link Mode#STRICT} follows the open spec exactly and rejects with a concrete
 * reason (used at the install gate and by the validation test matrix). {@link Mode#LENIENT} —
 * the runtime default — degrades common community deviations with warnings instead of losing
 * the skill: a missing name falls back to the directory name, a mismatched name defers to the
 * directory, a missing description is synthesized from the body's first paragraph, oversize
 * fields are truncated, and structural frontmatter problems are warned about and skipped.
 * Unknown top-level fields are always ignored, per the spec's forward-compatibility rule.
 */
public final class SkillMdParser {

    public static final int MAX_NAME_LENGTH = 64;
    public static final int MAX_DESCRIPTION_LENGTH = 1024;
    public static final int MAX_COMPATIBILITY_LENGTH = 500;
    /** Bodies past this size stay loadable but warn: details belong in references/. */
    public static final int BODY_LINE_WARNING_THRESHOLD = 500;

    private static final Pattern NAME_PATTERN = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");
    private static final Set<String> KNOWN_FIELDS = Set.of(
            "name", "description", "license", "compatibility", "metadata", "allowed-tools");

    /** How frontmatter violations are treated. */
    public enum Mode {
        /** Spec-exact: any violation rejects the skill with a reason. */
        STRICT,
        /** Runtime default: degrade with warnings, never lose a loadable skill. */
        LENIENT
    }

    /** Outcome of one parse: either a {@link SkillMd}, or a rejection reason plus warnings. */
    public record Result(SkillMd skill, String error, List<String> warnings) {

        public boolean success() {
            return error == null;
        }
    }

    private final Mode mode;

    /** Creates a lenient parser, the runtime loading default. */
    public SkillMdParser() {
        this(Mode.LENIENT);
    }

    public SkillMdParser(Mode mode) {
        this.mode = mode == null ? Mode.LENIENT : mode;
    }

    public Mode mode() {
        return mode;
    }

    public Result parse(Path skillMdFile) {
        List<String> lines;
        try {
            lines = Files.readAllLines(skillMdFile, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return error("无法读取 SKILL.md: " + e.getMessage());
        }
        List<String> warnings = new ArrayList<>();
        List<String> frontmatter;
        List<String> bodyLines;
        if (lines.isEmpty() || !lines.get(0).trim().equals("---")) {
            if (mode == Mode.STRICT) {
                return error("SKILL.md 缺少 frontmatter，首行必须是 ---");
            }
            warnings.add("SKILL.md 缺少 frontmatter，整个文件按正文处理");
            frontmatter = List.of();
            bodyLines = lines;
        } else {
            int close = -1;
            for (int i = 1; i < lines.size(); i++) {
                if (lines.get(i).trim().equals("---")) {
                    close = i;
                    break;
                }
            }
            if (close < 0) {
                if (mode == Mode.STRICT) {
                    return error("frontmatter 未闭合，缺少结束的 ---");
                }
                // Best effort: the remaining lines are parsed as frontmatter, the body is lost.
                warnings.add("frontmatter 未闭合，剩余内容按 frontmatter 解析，正文丢失");
                frontmatter = lines.subList(1, lines.size());
                bodyLines = List.of();
            } else {
                frontmatter = lines.subList(1, close);
                bodyLines = lines.subList(close + 1, lines.size());
            }
        }

        ParsedFrontmatter parsed = parseFrontmatter(frontmatter, warnings);
        warnings.addAll(parsed.warnings);
        if (parsed.error != null) {
            return new Result(null, parsed.error, warnings);
        }
        String dirName = skillMdFile.getParent() == null
                ? "" : skillMdFile.getParent().getFileName().toString();

        String name = parsed.scalars.get("name");
        if (mode == Mode.STRICT) {
            // Spec order, one concrete reason per rejection.
            if (name == null || name.isEmpty()) {
                return new Result(null, "缺少必填字段 name", warnings);
            }
            if (name.length() > MAX_NAME_LENGTH) {
                return new Result(null,
                        "name 超过 " + MAX_NAME_LENGTH + " 字符上限（" + name.length() + " 字符）",
                        warnings);
            }
            if (!NAME_PATTERN.matcher(name).matches()) {
                return new Result(null,
                        "name 不合法 '" + name + "'：仅允许小写字母、数字与连字符，"
                                + "不能以连字符开头结尾或连续出现", warnings);
            }
            if (!name.equals(dirName)) {
                return new Result(null, "name 必须与父目录同名：'" + name + "' != '" + dirName + "'",
                        warnings);
            }
        } else {
            if (name == null || name.isEmpty()) {
                name = dirName;
                warnings.add("缺少 name，已用目录名兜底：'" + dirName + "'");
            } else if (!name.equals(dirName)) {
                warnings.add("name '" + name + "' 与目录不一致，按目录名作为身份：'" + dirName + "'");
                name = dirName;
            }
            if (name.length() > MAX_NAME_LENGTH) {
                warnings.add("目录名超过 " + MAX_NAME_LENGTH + " 字符（宽松模式保留目录名作为身份）");
            }
            if (!NAME_PATTERN.matcher(name).matches()) {
                warnings.add("目录名不符合 name 字符规范：" + name);
            }
        }

        String description = parsed.scalars.get("description");
        if (description == null || description.isEmpty()) {
            if (mode == Mode.STRICT) {
                return new Result(null, "缺少必填字段 description", warnings);
            }
            description = firstParagraph(bodyLines);
            warnings.add(description.isEmpty()
                    ? "缺少 description 且正文为空，通告描述将为空"
                    : "缺少 description，已取正文首段作为通告描述");
        } else if (description.length() > MAX_DESCRIPTION_LENGTH) {
            if (mode == Mode.STRICT) {
                return new Result(null,
                        "description 超过 " + MAX_DESCRIPTION_LENGTH + " 字符上限（"
                                + description.length() + " 字符）", warnings);
            }
            description = description.substring(0, MAX_DESCRIPTION_LENGTH);
            warnings.add("description 超过 " + MAX_DESCRIPTION_LENGTH + " 字符，已截断");
        }

        String compatibility = parsed.scalars.get("compatibility");
        if (compatibility != null && compatibility.length() > MAX_COMPATIBILITY_LENGTH) {
            if (mode == Mode.STRICT) {
                return new Result(null,
                        "compatibility 超过 " + MAX_COMPATIBILITY_LENGTH + " 字符上限（"
                                + compatibility.length() + " 字符）", warnings);
            }
            compatibility = compatibility.substring(0, MAX_COMPATIBILITY_LENGTH);
            warnings.add("compatibility 超长，已截断");
        }
        int bodyLineCount = bodyLines.size();
        if (bodyLineCount > BODY_LINE_WARNING_THRESHOLD) {
            warnings.add("正文 " + bodyLineCount + " 行，超过 " + BODY_LINE_WARNING_THRESHOLD
                    + " 行软约束，建议把细节下沉到 references/");
        }
        SkillMd skill = new SkillMd(name, description, parsed.scalars.get("license"), compatibility,
                parsed.metadata, parsed.allowedTools, String.join("\n", bodyLines), bodyLineCount,
                skillMdFile.getParent());
        return new Result(skill, null, warnings);
    }

    private static Result error(String reason) {
        return new Result(null, reason, List.of());
    }

    private ParsedFrontmatter parseFrontmatter(List<String> lines, List<String> warnings) {
        ParsedFrontmatter out = new ParsedFrontmatter();
        String currentKey = null;
        boolean metadataSeen = false;
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i);
            if (raw.isBlank()) {
                continue;
            }
            int lineNo = i + 2; // frontmatter starts at file line 2
            boolean indented = raw.charAt(0) == ' ' || raw.charAt(0) == '\t';
            if (!indented) {
                int colon = raw.indexOf(':');
                if (colon <= 0) {
                    if (violation(out, warnings, "frontmatter 第 " + lineNo + " 行不是 key: value 形式："
                            + raw.trim())) {
                        return out;
                    }
                    continue;
                }
                String key = raw.substring(0, colon).trim();
                String value = raw.substring(colon + 1).trim();
                currentKey = key;
                if (!key.equals(key.toLowerCase(Locale.ROOT)) && isKnownIgnoreCase(key)) {
                    String normalized = key.toLowerCase(Locale.ROOT);
                    if (violation(out, warnings, "识别字段必须小写：'" + key + "'（第 " + lineNo
                            + " 行），已按 '" + normalized + "' 处理")) {
                        return out;
                    }
                    key = normalized;
                    currentKey = key;
                }
                if (!KNOWN_FIELDS.contains(key)) {
                    continue; // 未知顶层字段忽略，为标准新增字段留前向兼容
                }
                boolean duplicate = "metadata".equals(key) ? metadataSeen : out.scalars.containsKey(key);
                if (duplicate) {
                    if (violation(out, warnings, "识别字段重复出现：'" + key + "'（第 " + lineNo
                            + " 行），保留第一个值")) {
                        return out;
                    }
                    continue;
                }
                if ("metadata".equals(key)) {
                    metadataSeen = true;
                    if (!value.isEmpty()) {
                        if (violation(out, warnings, "metadata 必须是嵌套映射，不允许标量值（第 " + lineNo
                                + " 行），已忽略该值")) {
                            return out;
                        }
                    }
                    continue;
                }
                if (value.startsWith("[") || value.startsWith("{")) {
                    if (violation(out, warnings, "标量字段 '" + key + "' 不允许集合值（第 " + lineNo
                            + " 行），已跳过该字段")) {
                        return out;
                    }
                    continue;
                }
                out.scalars.put(key, unquote(value));
            } else {
                if (currentKey == null) {
                    if (violation(out, warnings, "frontmatter 第 " + lineNo
                            + " 行是缩进值，但没有所属字段，已跳过")) {
                        return out;
                    }
                    continue;
                }
                if (!KNOWN_FIELDS.contains(currentKey)) {
                    continue; // 未知字段的嵌套内容一并忽略
                }
                if (!"metadata".equals(currentKey)) {
                    if (violation(out, warnings, "标量字段 '" + currentKey + "' 不允许集合值（第 " + lineNo
                            + " 行），已跳过该行")) {
                        return out;
                    }
                    continue;
                }
                String trimmed = raw.trim();
                int colon = trimmed.indexOf(':');
                if (trimmed.startsWith("-") || colon <= 0) {
                    out.warnings.add("metadata 第 " + lineNo + " 行是坏条目，已跳过：" + trimmed);
                    continue;
                }
                String subKey = trimmed.substring(0, colon).trim();
                String subValue = unquote(trimmed.substring(colon + 1).trim());
                if (subKey.isEmpty() || subValue.startsWith("[") || subValue.startsWith("{")) {
                    out.warnings.add("metadata 第 " + lineNo + " 行是坏条目，已跳过：" + trimmed);
                    continue;
                }
                if (out.metadata.containsKey(subKey)) {
                    out.warnings.add("metadata 键 '" + subKey + "' 重复，保留第一个值（第 " + lineNo + " 行）");
                    continue;
                }
                out.metadata.put(subKey, subValue);
            }
        }
        String allowedTools = out.scalars.remove("allowed-tools");
        out.allowedTools = allowedTools == null || allowedTools.isBlank()
                ? List.of()
                : List.of(allowedTools.trim().split("\\s+"));
        return out;
    }

    /**
     * Records one violation: in strict mode it rejects the skill (returns true, parsing stops);
     * in lenient mode it downgrades to a warning (returns false, parsing continues).
     */
    private boolean violation(ParsedFrontmatter out, List<String> warnings, String message) {
        if (mode == Mode.STRICT) {
            out.error = message;
            return true;
        }
        warnings.add(message + "（宽松降级）");
        return false;
    }

    /** First non-heading text of the body, as the fallback announcement description. */
    private static String firstParagraph(List<String> bodyLines) {
        StringBuilder paragraph = new StringBuilder();
        for (String line : bodyLines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                if (paragraph.length() > 0) {
                    break;
                }
                continue;
            }
            if (trimmed.startsWith("#")) {
                continue; // 标题是指示不是描述
            }
            if (paragraph.length() > 0) {
                paragraph.append(' ');
            }
            paragraph.append(trimmed);
            if (paragraph.length() >= 200) {
                break;
            }
        }
        String text = paragraph.toString();
        return text.length() > MAX_DESCRIPTION_LENGTH
                ? text.substring(0, MAX_DESCRIPTION_LENGTH) : text;
    }

    private static boolean isKnownIgnoreCase(String key) {
        for (String known : KNOWN_FIELDS) {
            if (known.equalsIgnoreCase(key)) {
                return true;
            }
        }
        return false;
    }

    private static String unquote(String value) {
        if (value.length() >= 2) {
            char first = value.charAt(0);
            char last = value.charAt(value.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return value.substring(1, value.length() - 1);
            }
        }
        return value;
    }

    private static final class ParsedFrontmatter {

        final Map<String, String> scalars = new LinkedHashMap<>();
        final Map<String, String> metadata = new LinkedHashMap<>();
        final List<String> warnings = new ArrayList<>();
        List<String> allowedTools = List.of();
        String error;
    }
}
