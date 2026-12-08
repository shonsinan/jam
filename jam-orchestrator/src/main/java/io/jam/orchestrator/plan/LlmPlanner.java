package io.jam.orchestrator.plan;

import io.jam.tool.ToolDescriptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Default planner: analyses the objective and emits a structured plan.
 *
 * <p>For simple tasks (greetings, single questions, straightforward tool calls) it emits a single
 * "respond" step. For complex tasks (multi-part requests, tasks involving multiple tools, tasks
 * that mention "步骤"/"plan"/"设计"/"架构" etc.) it generates a multi-step plan with explicit
 * sub-objectives, so the model has a structured roadmap to follow.
 *
 * <p>Tool-level execution within each step is still driven by the model via function calling;
 * the plan provides the high-level decomposition.
 */
public class LlmPlanner implements Planner {

    private static final List<String> COMPLEX_KEYWORDS = List.of(
            "步骤", "分步", "计划", "plan", "设计", "架构", "方案", "比较", "分析",
            "多个", "然后", "接着", "先", "再", "最后", "step", "first", "then", "finally",
            "design", "architecture", "compare", "analyze", "workflow", "流程"
    );

    private static final int COMPLEX_INPUT_THRESHOLD = 80;

    @Override
    public Plan plan(PlanningContext context) {
        String objective = context.objective();
        if (objective == null || objective.isBlank()) {
            return new Plan("", List.of(new PlanStep(0, "respond", "", Map.of())));
        }

        if (!isComplex(objective, context.tools())) {
            PlanStep step = new PlanStep(0, "respond", objective, Map.of());
            return new Plan(objective, List.of(step));
        }

        return buildComplexPlan(objective, context);
    }

    private static boolean isComplex(String objective, List<ToolDescriptor> tools) {
        String lower = objective.toLowerCase();
        for (String keyword : COMPLEX_KEYWORDS) {
            if (lower.contains(keyword.toLowerCase())) {
                return true;
            }
        }
        if (objective.length() > COMPLEX_INPUT_THRESHOLD) {
            return true;
        }
        return false;
    }

    private Plan buildComplexPlan(String objective, PlanningContext context) {
        List<PlanStep> steps = new ArrayList<>();

        // Step 1: analyse the request and identify sub-tasks
        steps.add(new PlanStep(0, "think",
                "分析用户请求，识别需要完成的子任务和所需工具", Map.of()));

        // Step 2: for each available tool that might be relevant, add an execution step
        List<ToolDescriptor> tools = context.tools();
        boolean hasSearchTool = false;
        boolean hasShellTool = false;
        for (ToolDescriptor tool : tools) {
            if ("web_search".equals(tool.name())) {
                hasSearchTool = true;
            } else if ("shell".equals(tool.name())) {
                hasShellTool = true;
            }
        }

        if (hasSearchTool) {
            steps.add(new PlanStep(steps.size(), "tool",
                    "如需联网信息，使用 web_search 搜索相关资料", Map.of("tool", "web_search")));
        }
        if (hasShellTool) {
            steps.add(new PlanStep(steps.size(), "tool",
                    "如需本地执行，使用 shell 工具运行命令", Map.of("tool", "shell")));
        }

        // Step 3: synthesize the results
        steps.add(new PlanStep(steps.size(), "think",
                "综合所有信息和工具结果，组织最终回复", Map.of()));

        // Step 4: respond
        steps.add(new PlanStep(steps.size(), "respond",
                "向用户提供完整、结构化的回复", Map.of()));

        return new Plan(objective, steps);
    }
}
