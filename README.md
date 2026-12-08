<div align="center">

# Jam Agent Framework

**基于 Java 的微内核 Agent 开发框架**

[![Java](https://img.shields.io/badge/Java-17-blue.svg)](https://openjdk.org/projects/jdk/17/)
[![Maven](https://img.shields.io/badge/Maven-3.8%2B-C71A36.svg)](https://maven.apache.org/)
[![JavaFX](https://img.shields.io/badge/JavaFX-17.0.10-green.svg)](https://openjfx.io/)
[![UI](https://img.shields.io/badge/UI-HTML%20%7C%20JavaFX-6f42c1.svg)](#ui-组件)
[![Version](https://img.shields.io/badge/version-0.1.0--SNAPSHOT-orange.svg)]()

参考 Apache Dubbo 的微内核与 SPI 扩展思想构建的 Java Agent 框架：核心组件可替换、启动组件可观测、运行状态可管理。

</div>

---

## 目录

- [简介](#简介)
- [特性](#特性)
- [架构](#架构)
- [模块结构](#模块结构)
- [快速开始](#快速开始)
- [配置说明](#配置说明)
- [组件体系](#组件体系)
- [逻辑组件（Agent 灵魂）](#逻辑组件agent-灵魂)
- [分层记忆](#分层记忆)
- [执行预算与验证](#执行预算与验证)
- [工具与私有能力](#工具与私有能力)
- [UI 组件](#ui-组件)
- [扩展开发](#扩展开发)
- [运行时流程](#运行时流程)
- [测试](#测试)
- [项目结构](#项目结构)
- [已知限制](#已知限制)
- [贡献](#贡献)
- [许可证](#许可证)

## 简介

Jam 是一个用 Java 17 编写的 Agent 开发框架。它把 Agent 拆分为一组通过 SPI 发现、可独立替换的组件，并由 Bootstrap 在启动时完成装配：

- **微内核**：`ExtensionLoader` 负责扩展发现、实例化、Wrapper 与 Setter 注入，扩展声明放在 `META-INF/jam/`。
- **分层组件**：LLM、Memory、Tool、Orchestrator、Logic、Capability、UI 各自独立，按需引入。
- **启动可视化**：启动时生成组件清单，缺少大模型连接、输入输出等核心组件时直接启动失败。
- **动态管理界面**：HTML / JavaFX 两种 UI，根据当前实际加载的组件渲染可用功能。

> 当前版本为 `0.1.0-SNAPSHOT`，定位是面向学习、验证与二次开发的框架基础工程。

## 特性

- **Dubbo 风格 SPI**：`@SPI`、`@Adaptive`、`@Activate`、Wrapper、Setter 注入，支持按名称选择扩展。
- **默认核心组件**：Mock / OpenAI 兼容模型、内存存储、上下文装配、工具调用、Agent 循环全部开箱可用。
- **逻辑组件**：意图识别 → 任务规则 → 上下文管理 → 循环控制 → 答案打分，每个环节都是可替换子组件。
- **多模型与自动路由**：一个 Agent 可装配多个模型配置，`routing.mode=auto` 时按标签（fast/reasoning/tool-use/long-context 等）、意图与上下文估算逐轮选择模型。
- **工具生态**：内置工具（calculator、weather、web_search、shell、memory_write/search/forget）、YAML Skill、HTTP JSON-RPC MCP、私有能力动作。
- **交互式授权**：Agent 执行需要授权的工具（如 shell）前弹出确认对话框，用户可批准或拒绝；headless 模式下默认拒绝，可通过 `headless-approval-policy` 配置放行。
- **三级沙箱安全**：`LOCAL`（全盘访问）、`WORKSPACE`（限制工作区目录，检测路径逃逸）、`CLOUD`（隐藏 shell 工具，零文件访问），通过 YAML 配置切换。
- **分层记忆**：语义事实（PREFERENCE/DECISION/CONSTRAINT，TTL 90/180/365 天）、情景事件、会话窗口；事实取代链与重新激活；规则分类器；常驻记忆块按 token 预算注入上下文；支持 SQLite 持久化存储。
- **执行预算**：按任务难度分档（easy/medium/hard → 候选 2/4/8），无工具调用首步支持 best-of-N 多数投票；规则验证器检查答案并触发最多 2 轮修订；计划结构校验器。
- **工具自描述 UI**：工具通过 `Tool.ui()` 声明展示文字、icon、位置与激活方式，UI 加载工具后动态渲染；`jam.ui.features` 仅用于覆盖展示字段。
- **私有能力安全模型**：权限清单 + 白名单 + 审计 + 方法级权限校验，不做进程沙箱。
- **会话与事件**：`session.start`、`before.model.call`、`after.model.call`、`tool.after`、`session.end`、`logic.decision`、`interaction`。
- **双 UI**：零依赖原生 HTML 控制台、JavaFX 桌面控制台，均支持组件查看、对话、能力调用与审计查看；桌面 UI 支持工具执行授权对话框。
- **可观测性**：Metrics、Tracer、AuditSink 均可替换；审计保留最近记录供 UI 查询。

## 架构

```text
+-----------------------------------------------------------------------+
| UI 组件            html (JDK HttpServer + 原生页面)   desktop (JavaFX)  |
+-----------------------------------------------------------------------+
| Bootstrap          JamBootstrap -> ComponentAssembler -> JamApplication |
|                    ComponentInventory / 启动必需组件校验                 |
+----------------+----------------+----------------+---------------------+
| Agent          | Logic          | Orchestrator   | Capability          |
| AgentRuntime   | 意图识别        | Planner        | CapabilityLoader    |
| AgentControl   | 任务规则        | ActionExecutor | CapabilityHost      |
|                | 上下文管理      | Reflector      | 权限 / 白名单 / 审计  |
|                | 循环控制        | AgentRouter    |                     |
|                | 答案打分        |                |                     |
+----------------+----------------+----------------+---------------------+
| Components         LLM (mock/openai) | Memory | Tool (builtin/skill/mcp) |
+-----------------------------------------------------------------------+
| Kernel             ExtensionLoader(SPI) | EventBus | Config | Registry   |
|                    Protocol / Serialize / Transport | Proxy | Monitor    |
+-----------------------------------------------------------------------+
```

设计要点：

1. **内核极薄**：内核只提供扩展加载、事件、配置、序列化、注册表与监控能力。
2. **组件可替换**：所有能力通过接口 + SPI 名称选择，配置即可切换实现。
3. **装配与运行分离**：`ComponentAssembler` 只负责装配与校验，`JamApplication` 暴露稳定运行时 API。
4. **UI 与内核解耦**：UI 只依赖 `jam-ui-api` 中的 `UiContext` 窄接口，不依赖 Bootstrap 内部实现。
5. **能力自描述**：工具通过 `Tool.ui()` 声明 UI 展示与激活方式，UI 从已加载工具动态聚合功能；逻辑组件基于本轮可用工具集做决策。

## 模块结构

| 模块 | 说明 |
| --- | --- |
| `jam-common` | SPI 加载器、事件总线、通用模型与工具类 |
| `jam-config` | YAML 配置加载（支持 kebab-case）与配置校验 |
| `jam-registry` | 组件注册表与组件描述 |
| `jam-monitor` | Metrics、Tracer、AuditSink |
| `jam-protocol` / `jam-proxy` | 序列化、传输、RPC、动态代理与拦截器 |
| `jam-orchestrator` | Planner、ActionExecutor、Reflector、AgentRouter |
| `jam-components/jam-llm` | `ChatModel` / `LlmProvider`，内置 `mock`、`openai` |
| `jam-components/jam-memory` | `MemoryStore`、`ContextAssembler` |
| `jam-components/jam-tool` | `ToolInvoker`、内置工具、`ToolUi` 功能声明、Skill、MCP |
| `jam-components/jam-agent` | `AgentRuntime`、`AgentDefinition`、`AgentSession`、`SandboxLevel` |
| `jam-logic` | 逻辑组件、5 个子组件（意图/规则/上下文/循环/打分）、执行预算与验证器 |
| `jam-capability/jam-capability-api` | 私有能力 API、权限注解、`AgentControl` 控制面 |
| `jam-capability/jam-capability-loader` | 能力清单加载、白名单、权限守卫与审计 |
| `jam-ui/jam-ui-api` | `UiProvider`、`UiContext`、`InteractionHandler` 与 UI DTO |
| `jam-ui/jam-ui-html` | HTML 管理控制台（HTTP JSON API + 单页） |
| `jam-ui/jam-ui-desktop` | JavaFX 桌面管理控制台 |
| `jam-bootstrap` | 组件装配、组件清单、启动校验、UI 自动启动 |
| `jam-examples/jam-example-cli` | 可执行 Demo（含示例私有能力与 Skill） |

## 快速开始

### 环境要求

- JDK 17+
- Maven 3.8+
- 可选：联网环境（仅使用 `openai` 模型时需要）

### 构建与运行

```bash
git clone <your-repo-url>
cd jam

# 构建全部模块并运行测试
mvn clean package

# 运行内置 Mock 模型 Demo
java -jar jam-examples/jam-example-cli/target/jam-example-cli-0.1.0-SNAPSHOT.jar \
  --prompt "帮我算 12*8"
```

输出示例：

```text
[jam] components loaded: [config[core], event-bus[core], ..., logic.scorer[logic], ...]
[jam] capabilities loaded: [workspace]
[jam] Q: 帮我算 12*8
[jam] A: 工具[calculator]返回：96
[jam] steps=2, finishReason=stop
```

### 启动管理 UI

```bash
# HTML 控制台，浏览器访问 http://127.0.0.1:8090/
java -jar jam-examples/jam-example-cli/target/jam-example-cli-0.1.0-SNAPSHOT.jar \
  --ui html --ui-port 8090

# JavaFX 桌面控制台（headless 环境会自动跳过）
java -jar jam-examples/jam-example-cli/target/jam-example-cli-0.1.0-SNAPSHOT.jar \
  --ui desktop
```

打开 HTML 控制台后，输入框下方会显示由工具声明的功能图标。以 `web_search` 为例：点击“联网搜索”图标使其高亮后，本轮对话模型才能看到并调用搜索工具；再次点击可取消。未高亮时搜索工具对模型不可见。

### Demo 参数

| 参数 | 说明 |
| --- | --- |
| `--prompt <text>` | 发送给 Agent 的输入 |
| `--session <id>` | 会话 ID，默认 `default` |
| `--config <path>` | 指定 YAML 配置文件 |
| `--action <capability:action>` | 调用私有能力动作，如 `workspace:summarizeWorkspace` |
| `--action-args <json>` | 动作参数 JSON |
| `--capability-mode <STRICT\|PERMISSIVE>` | 能力白名单模式 |
| `--capability-whitelist <a,b\|none>` | 能力白名单 |
| `--ui <none\|html\|desktop>` | 启动 UI，覆盖配置文件 |
| `--ui-port <port>` | HTML UI 端口 |
| `--logic <true\|false>` | 启用或关闭逻辑组件 |
| `--help` | 打印帮助 |

### 编程方式使用

```java
import io.jam.agent.AgentResponse;
import io.jam.bootstrap.JamApplication;
import io.jam.bootstrap.JamBootstrap;

try (JamApplication app = JamBootstrap.startFromClasspath("application.yaml")) {
    AgentResponse response = app.chat("default", "你好，介绍一下你自己");
    System.out.println(response.content());

    // 查看启动加载的组件
    app.components().forEach(c ->
            System.out.println(c.id() + " [" + c.layer() + "] required=" + c.required()));
}
```

## 配置说明

配置文件默认加载 classpath 下的 `application.yaml`，根节点为 `jam`。

```yaml
jam:
  application:
    name: jam-demo
  extension:
    dir: ./ext
  agent:
    default:
      name: default
      system-prompt: "You are a helpful agent. Use tools when they help."
      model:                    # 默认模型，始终装配；fixed 模式固定使用它
        id: standard
        provider: mock          # mock | openai
        name: mock-echo
        temperature: 0.2
        max-tokens: 2048
        base-url: ""            # openai 兼容服务地址
        api-key: ""             # 可改用环境变量 JAM_LLM_API_KEY
        tags: [fast, cheap, tool-use, default]
        context-window: 8192
        priority: 0
      models:                   # 可选，供 auto 路由选择的额外模型
        - id: deep
          provider: mock
          name: mock-echo
          tags: [reasoning, strong, tool-use, long-context]
          context-window: 32000
          priority: 10
      routing:
        mode: auto              # fixed | auto
        fallback: standard
        long-context-threshold: 4000
      tools:
        - calculator
        - weather
        - echo
        - web_search
        - shell
        - memory_write
        - memory_search
        - memory_forget
      max-steps: 8
      capabilities:
        - workspace
  logic:
    enabled: true
    engine: default
    intent: rule
    rules: default
    context: default
    loop: default
    scorer: default
    answer-threshold: 0.5
    max-context-messages: 24
    execution:
      mode: auto              # single | auto
      max-actions: 24
      max-revisions: 2
      candidates-easy: 2
      candidates-medium: 4
      candidates-hard: 8
      max-candidates: 8
  memory:
    enabled: true
    scope: default
    resident-budget: 600      # token budget for the resident memory block
    window: 20                # recent session records loaded into context
  capability:
    mode: PERMISSIVE            # PERMISSIVE | STRICT
    whitelist: []
    audit:
      sink: logging             # logging | memory
  monitor:
    metrics: simple
    tracer: noop
  ui:
    type: none                  # none | html | desktop
    host: 127.0.0.1
    port: 8090
    # features: 可选，仅覆盖工具自描述的展示字段（见“功能开关”）
```

### UI 功能由工具声明

每个工具可实现 `Tool.ui()` 返回 `ToolUi`，UI 在加载工具后自动获得功能清单，无需集中配置：

```java
@Override
public ToolUi ui() {
    // 触发式：默认隐藏，用户点击激活后本轮才可调用
    return ToolUi.triggered("联网搜索", "globe", "开启后，本轮对话可调用联网搜索工具", 10);
}
```

未声明 `ui()` 的工具不会出现在功能栏中，但仍按正常规则可用。`jam.ui.features` 只在需要覆盖文字、icon、排序等展示字段时使用：

```yaml
jam:
  ui:
    features:
      - id: web_search        # 与工具名一致即覆盖该工具声明的展示
        label: 查资料
        icon: globe
        order: 1
```

若配置的 `id` 没有对应工具声明，则按传统方式创建功能，并通过 `tools` 指定要门控的工具。

### 使用 OpenAI 兼容模型

```yaml
model:
  provider: openai
  name: gpt-4o-mini
  base-url: https://api.openai.com/v1
  api-key: ""
```

未配置 `api-key` 时会读取环境变量 `JAM_LLM_API_KEY`；任何兼容 `/chat/completions` 的服务均可接入。

### 多模型与自动路由

一个 Agent 可以装配多个模型配置（`model` + `models[]`），并通过 `routing.mode` 选择策略：

- `fixed`：始终使用 `model`，行为与单模型配置一致。
- `auto`：每轮请求按模型标签和上下文估算自动选择。

**模型标签**（`tags`，定义见 `io.jam.llm.ModelTags`）：

| 标签 | 含义 | auto 下的作用 |
| --- | --- | --- |
| `fast` | 低延迟 | 普通问答优先 |
| `cheap` | 低成本 | 普通问答优先 |
| `reasoning` | 强推理 | 工具/复杂任务优先 |
| `strong` | 强能力（推理别名） | 工具/复杂任务优先 |
| `tool-use` | 函数调用可靠 | 工具任务优先 |
| `long-context` | 大上下文窗口 | 长输入（超过阈值）优先 |
| `vision` | 支持图片输入 | 预留，多模态接入后启用 |
| `code` | 代码能力 | 预留，可按意图扩展 |
| `default` | 通用兜底 | 同分时略加权 |

**auto 选择流程**：

1. 估算本轮消息 token（字符数/4）；`context-window` 小于估算值的模型直接排除。
2. 按意图与标签打分：`TOOL_TASK` 偏好 `reasoning`/`strong` 与 `tool-use`；其他意图偏好 `fast`/`cheap`。
3. 估算值超过 `long-context-threshold` 时，`long-context` 模型获得额外分数。
4. 同分时按 `priority`（大者优先）、再按模型 id 排序。
5. 无可用模型时使用 `routing.fallback`，再退回默认模型。

路由结果会以 `logic.decision` 事件（`stage=model`）发布，包含模型 id、provider、意图与 token 估算，便于 UI 展示与审计。每轮独立选择模型，同一会话的不同请求可以使用不同模型。

### 配置项速查

| 配置 | 说明 |
| --- | --- |
| `jam.application.name` | 应用名称，展示在 UI 与日志中 |
| `jam.extension.dir` | 外部插件 jar 目录，默认 `./ext` |
| `jam.agent.default.*` | 默认 Agent 的系统提示、模型、工具、能力、最大步数 |
| `jam.agent.default.sandbox-level` | 沙箱安全级别：`local`（全盘访问）、`workspace`（工作区限制）、`cloud`（无文件访问） |
| `jam.agent.default.workspace-dir` | 工作区根目录（workspace 模式下限制 shell 的 cwd） |
| `jam.agent.default.headless-approval-policy` | headless 模式下需要授权的工具策略：`deny`（默认阻止）、`allow`（放行） |
| `jam.agent.default.models` | 额外模型配置：id、provider、name、tags、context-window、priority |
| `jam.agent.default.routing.mode` | `fixed` 固定默认模型；`auto` 按标签自动选择 |
| `jam.agent.default.routing.fallback` | auto 无可用模型时回退的模型 id |
| `jam.agent.default.routing.long-context-threshold` | 触发 `long-context` 加权的估算 token 阈值 |
| `jam.logic.*` | 逻辑组件开关、引擎与各子组件实现名、打分阈值、上下文窗口 |
| `jam.logic.execution.*` | 执行预算：mode（single/auto）、max-actions、max-revisions、候选档位 |
| `jam.memory.*` | 分层记忆：enabled、scope、resident-budget（常驻块 token 预算）、window |
| `jam.capability.mode` | `PERMISSIVE` 加载全部能力；`STRICT` 仅加载白名单 |
| `jam.capability.audit.sink` | 审计输出目标 |
| `jam.monitor.metrics/tracer` | 监控扩展实现名 |
| `jam.ui.type` | 启动后自动打开的 UI 类型 |
| `jam.ui.features` | 可选覆盖：按工具名覆盖 label/icon/tooltip/placement/激活状态/排序；无对应工具声明时创建带 `tools` 的独立功能 |

## 组件体系

启动时 `ComponentAssembler` 会向 `ComponentInventory` 注册所有已装配组件，并通过 `verifyRequired()` 做强校验。

**必需核心组件**（缺失即启动失败）：

| 组件 ID | 作用 |
| --- | --- |
| `event-bus` | 事件总线 |
| `llm.provider` / `llm.chat-model` | 大模型连接与对话能力 |
| `memory.store` / `memory.context` | 记忆存储与上下文装配（输入侧） |
| `tool.invoker` | 工具调用与输出执行 |
| `agent.runtime` / `agent.control` | Agent 循环与控制面 |

其他组件（`config`、`audit`、`metrics`、`tracer`、`plugin-loader`、`tool.registry`、`orchestrator.*`、`capability.*`、`logic.*`、`ui.*`）会以 `active` / `disabled` / `skipped` 状态出现在组件清单中。

```java
// 查看组件清单
app.components().forEach(component -> {
    System.out.printf("%s | %s | %s | required=%s | %s%n",
            component.id(), component.layer(), component.implementation(),
            component.required(), component.features());
});
```

## 逻辑组件（Agent 灵魂）

`jam-logic` 把 Agent 的“思考过程”拆成可替换子组件：

| 子组件 | 默认实现 | 职责 |
| --- | --- | --- |
| `IntentClassifier` | `RuleIntentClassifier` | 识别意图（问候、问答、工具任务、记忆写入/查询、总结）并抽取实体 |
| `TaskRuleEngine` | `DefaultTaskRuleEngine` | 输入校验、工具可用性校验、步数预算 |
| `ContextManager` | `DefaultContextManager` | 组装系统提示、意图提示、记忆窗口并裁剪上下文 |
| `LoopController` | `DefaultLoopController` | 根据步数、工具调用、错误与答案分数决定继续或停止 |
| `AnswerScorer` | `DefaultAnswerScorer` | 基于非空、工具证据、词元重叠、错误信号给答案打分 |
| `LogicEngine` | `DefaultLogicEngine` | 聚合以上子组件，供 `AgentRuntime` 调用 |

思考流程与 `DefaultAgentRuntime` 的集成方式：

```text
用户输入
  -> LogicEngine.classify(input)          识别意图与实体
  -> LogicEngine.applyRules(TaskContext)  规则校验，必要时拒绝或收紧步数
  -> LogicEngine.manageContext(...)       构建带意图提示与记忆窗口的消息
  -> Planner / ChatModel / Tool 循环       调用模型，执行工具
  -> LogicEngine.score(ScoreRequest)      对当前答案打分
  -> LogicEngine.decide(LoopState)        继续思考或结束
```

- `jam.logic.enabled: false` 时退回原有 Reflector 流程，行为与未引入逻辑组件一致。
- 每次意图、规则与循环决策都会发布 `logic.decision` 事件，可在日志或能力中消费。

### 分层记忆

`jam-memory` 提供三层记忆与会话窗口：

| 层 | 说明 | 生命周期 |
| --- | --- | --- |
| 会话（Session） | 当前会话的原始消息记录 | 会话结束后丢弃 |
| 情景（Episodic） | 带时间戳与来源轮次的事件摘要 | 按时间倒序检索 |
| 语义（Semantic） | 跨会话持久事实，按 scope+kind+subject+attribute 唯一 | TTL 过期后自动标记为 EXPIRED |

**语义事实**（`SemanticFact`）：

- 三种 `FactKind`：`PREFERENCE`（importance=1, TTL=90 天）、`DECISION`（2, 180 天）、`CONSTRAINT`（3, 365 天）。
- 同一 key 写入新值时，旧事实标记为 `SUPERSEDED` 并记录取代链（`supersededBy`）；再次写入旧值则重新激活（`REACTIVATED`）。
- `sweepExpired(now)` 批量过期超 TTL 的事实；`purgeSubject` 按主题清除事实与事件。

**规则分类器**（`RuleMemoryClassifier`）按 R1→R4 顺序判定去向：

| 规则 | 条件 | 去向 |
| --- | --- | --- |
| R1 | 大段原始材料（>800 字符） | ARCHIVE |
| R2 | 带时间戳或来源轮次 | EPISODIC |
| R3 | 跨会话且有 subject+attribute+value | SEMANTIC |
| R4 | 仅当前会话有用 | SESSION |
| R0 | 无法判定 | 拒收 |

**常驻记忆块**（`ResidentBlockRenderer`）：

- 每轮请求构建时，从语义事实与情景事件中筛选 `alwaysNeeded` 且 active 的事实，按 importance → recency 排序。
- 在 token 预算内（默认 600）渲染为 `<memory-block>` 系统消息，插入在 system prompt 之后、会话历史之前。
- 超出预算的事实以"另有 N 条未常驻"提示，Agent 可通过 `memory_search` 工具按需检索。

**记忆工具**（Agent 主动读写）：

| 工具 | 说明 | UI |
| --- | --- | --- |
| `memory_write` | 写入或取代语义事实 | — |
| `memory_search` | 按关键词检索事实与事件 | 默认开启（file 图标） |
| `memory_forget` | 按主题清除记忆 | — |

配置：

```yaml
jam:
  memory:
    enabled: true
    store: in-memory       # in-memory（默认）| persistent（SQLite 持久化）
    scope: default           # 事实与事件的 scope 命名空间
    resident-budget: 600     # 常驻块 token 预算
    window: 20               # 加载的最近会话记录数
```

`store: persistent` 使用 `jam-memory-sqlite` 模块，语义事实存储在 SQLite 数据库中（默认路径 `系统临时目录/jam-memory.sqlite`），进程重启后自动重建倒排索引和向量索引。倒排索引使用中文二元组分词（BigramTokenizer），向量索引使用 256 维哈希嵌入（HashEmbedder），检索时三路融合评分（向量余弦 0.50 + 关键词覆盖率 0.32 + 时间衰减 0.10 + 重要度 0.08）。`jam-memory` 核心模块保持纯接口零外部依赖，SQLite 实现为独立可选子模块。

### 执行预算与验证

`jam-logic` 的执行层在 Agent 循环中引入 test-time compute 控制：

**预算档位**（`DefaultExecutionPolicy`）：

| 档位 | 触发条件 | 候选数 |
| --- | --- | --- |
| EASY | `TOOL_TASK` 意图，或短输入（<40 字符）且无难度关键词 | 2（工具任务固定 1） |
| MEDIUM | 40-200 字符，无难度关键词 | 4 |
| HARD | >200 字符，或含推理/证明/设计/规划/分析/比较/算法/架构/方案等关键词 | 8 |

- `mode=single` 时强制 1 候选（关闭 best-of-N，保留修订预算）。
- 工具任务始终单轨迹、不采样、不自查。

**Best-of-N**（`VoteAnswerSelector`）：

- 仅在首步且候选数 >1 且无工具调用时触发：重复调用模型 N 次，对归一化后的答案做多数投票。
- 票数相同时保留最早样本（确定性破平）。

**验证器**（`DefaultVerifier`）：

- 检查答案是否为空、是否包含错误标记（`ERROR:`）、是否有工具/步骤失败。
- 验证失败时发布 `logic.decision stage=verify` 事件，并追加反馈消息触发最多 `max-revisions` 轮修订。
- 超过修订次数仍失败则设置 `finishReason=verification_failed`。

**计划校验**（`PlanValidator`）：

- 校验计划结构：目标非空、步骤索引连续、描述非空、工具类型在当前可用工具集中存在。
- 无效计划回退为单步 `respond`。

配置：

```yaml
jam:
  logic:
    execution:
      mode: auto             # single | auto
      max-actions: 24
      max-revisions: 2
      candidates-easy: 2
      candidates-medium: 4
      candidates-hard: 8
      max-candidates: 8
```

## 工具与私有能力

### 内置工具、Skill 与 MCP

- **内置工具**：`calculator`、`weather`、`web_search`、`shell`、`memory_write`/`memory_search`/`memory_forget`。
- **web_search**：默认使用 Bing HTML 搜索（`cn.bing.com`），国内可直接访问，无需 API Key 和代理。支持结果质量评估与自动重试：首次搜索结果过少或缺少摘要时，自动简化查询词重试一次。可通过 `-Djam.web-search.endpoint` 或 `JAM_WEB_SEARCH_ENDPOINT` 指向兼容的 JSON 搜索服务（`{query}` 为查询占位符）；通过 `-Djam.web-search.proxy=host:port` 或 `JAM_WEB_SEARCH_PROXY` 配置 HTTP 代理。该工具声明"联网搜索"触发式功能（globe 图标）。
- **shell**：在宿主机执行命令并返回 exit code、stdout 和 stderr。Windows 使用 `cmd.exe /c`，其他系统使用 `/bin/sh -c`。该工具声明需要**逐次授权**的触发式功能（desktop 图标）——每次执行前弹出确认对话框，用户批准后才执行。安全配置：
  - `-Djam.shell.timeout-seconds=30`：单条命令超时（默认 30 秒，上限 300）。
  - `-Djam.shell.max-output-bytes=65536`：stdout/stderr 各自最大输出字节数（默认 64KB）。
  - `-Djam.shell.allowlist=echo,dir,git`：逗号分隔的允许命令首词白名单；未配置时不限制。
  - 沙箱 WORKSPACE 模式下：强制 cwd 为工作区目录，检测 `../`、绝对路径、UNC 路径等逃逸尝试并阻止。
  - 该工具以宿主进程权限运行，请谨慎授权。
- **memory_write/search/forget**：Agent 主动读写分层记忆的工具，参见[分层记忆](#分层记忆)。
- **Skill**：classpath 下的 YAML 清单，属于被动工具，例如：

  ```yaml
  name: echo
  description: Echo the given input back to the caller
  parameters:
    type: object
    properties:
      input:
        type: string
        description: text to echo
    required:
      - input
  responseTemplate: "echo: {input}"
  ```

- **MCP**：通过 HTTP JSON-RPC 接入远程 MCP Server（`initialize` / `tools/list` / `tools/call`）。

  ```bash
  -Djam.mcp.endpoint=http://127.0.0.1:3000/mcp
  -Djam.mcp.api-key=...
  # 或环境变量 JAM_MCP_ENDPOINT / JAM_MCP_API_KEY
  ```

### 私有能力（Capability）

私有能力与 Skill / MCP 的区别：Skill 与 MCP 是被 Agent 调用的工具，而私有能力持有受权限保护的控制面 `AgentControl`，可以反向读取会话、读写记忆、调用模型、调用工具、订阅事件、派生 SubAgent。

能力通过 `META-INF/jam-capabilities/<id>.json` 声明：

```json
{
  "id": "workspace",
  "name": "Workspace Capability",
  "version": "0.1.0",
  "entryClass": "io.jam.examples.WorkspaceCapability",
  "isolation": "IN_PROCESS",
  "permissions": [
    "session:read",
    "memory:read",
    "memory:write",
    "model:call",
    "tool:invoke:calculator",
    "event:subscribe"
  ],
  "hooks": ["onSessionStart", "onSessionEnd"],
  "actions": ["summarizeWorkspace"]
}
```

可用权限：`session:read`、`memory:read`、`memory:write`、`model:call`、`tool:invoke`、`event:subscribe`、`subagent:spawn`、`hook:register`。

安全约束：

- `STRICT` 模式下仅加载 `jam.capability.whitelist` 中的能力。
- `AgentControl` 的每次调用都会经过方法级权限校验，并写入审计。
- 审计记录可通过 `JamApplication.recentAudit(limit)` 或 UI 的 `/api/audit` 查看。
- 该模型是**进程内权限隔离**，不是沙箱；不要加载不可信代码。

## UI 组件

两种 UI 均实现 `UiProvider`，由 `jam.ui.type` 决定启动后自动打开。

### HTML 控制台

启动后访问 `http://<host>:<port>/`，页面每 5 秒刷新一次状态，并按 `layer` 分组渲染组件卡片、必需标记与 features。

| 端点 | 方法 | 说明 |
| --- | --- | --- |
| `/` | GET | 单页控制台 |
| `/api/state` | GET | 应用名、组件清单、能力清单、工具声明的功能清单 |
| `/api/chat` | POST | `{"sessionId":"default","input":"...","features":["web_search"]}` |
| `/api/action` | POST | `{"capabilityId":"workspace","action":"summarizeWorkspace","arguments":{}}` |
| `/api/audit?limit=50` | GET | 最近审计记录 |
| `/api/health` | GET | 健康检查 |

### 功能开关（激活门控）

- 输入框下方的功能栏来自已加载工具的 `Tool.ui()` 声明，按 `order` 排序；点击后高亮表示本轮激活。
- `ToolUi.triggered(...)` 表示触发式功能：未激活时其工具从本轮模型可见工具中移除；即使模型强行调用，Runtime 也会拒绝并提示用户先激活。
- `ToolUi.approvalRequired(...)` 表示触发式 + 逐次授权功能：除了需要激活外，每次执行前还会通过 `InteractionHandler` 弹出确认对话框，用户批准后才执行。`shell` 工具使用此模式。
- `ToolUi.onByDefault(...)` 表示默认开启、可手动关闭的功能。
- `/api/chat` 的 `features` 数组即本轮激活的功能 id（工具名）；桌面 UI 通过同一 `UiContext.chat(sessionId, input, activeFeatures)` 传递。
- icon 支持 `globe`、`file`、`image`、`desktop`、`tool`，分别对应联网搜索、文件、图片、电脑控制与通用工具。
- 逻辑组件（意图、规则、上下文、循环、打分）基于本轮实际可用工具做判断，因此会自然感知功能的启用状态。

### 交互式授权（InteractionHandler）

Agent 运行时可通过 `InteractionHandler` 接口与用户进行中途交互：

| 方法 | 用途 |
|------|------|
| `confirm(title, message)` | 确认对话框（工具执行授权） |
| `choose(title, message, options)` | 选择对话框 |
| `ask(title, message)` | 输入对话框 |

工作流程：

```text
模型返回 tool_call(shell, command="dir D:\")
    ↓
Runtime 检查 tool.ui().requiresApproval() == true
    ↓
调用 handler.confirm("工具执行授权", "即将执行: shell(command=dir D:\)")
    ↓
用户点击"确认" / "取消"
    ↓
确认 → 执行工具；取消 → 返回拒绝消息给模型
```

**Headless 模式**（无 UI，handler 为 null）：

- 默认 `headless-approval-policy: deny`：需要授权的工具被阻止执行，返回错误消息。
- 配置 `headless-approval-policy: allow`：跳过授权直接执行（适用于 CI/自动化场景）。

### 三级沙箱安全（SandboxLevel）

通过 `sandbox-level` 配置 Agent 的文件系统访问边界：

| 级别 | 说明 | shell 工具 | 路径限制 |
|------|------|-----------|---------|
| `local` | 完全信任，本地开发场景 | 可用（需授权） | 无限制 |
| `workspace` | 工作区信任，项目级 Agent | 可用（需授权） | cwd 锁定工作区，检测 `../` 和绝对路径逃逸 |
| `cloud` | 零信任，SaaS/API 部署 | 隐藏 | N/A |

配置：

```yaml
jam:
  agent:
    default:
      sandbox-level: workspace          # local | workspace | cloud
      workspace-dir: ${user.dir}        # 工作区根目录（workspace 模式）
      headless-approval-policy: deny    # deny | allow（headless 模式）
```

WORKSPACE 模式的路径逃逸检测覆盖：`../` 相对路径、Windows 盘符绝对路径（`C:\`）、UNC 路径（`\\server\`）、Unix 绝对路径（`/etc/`）、符号链接（通过 `getCanonicalFile()` 解析）。

### JavaFX 桌面控制台

包含 `Components`、`Chat`、`Capabilities`、`Audit` 四个标签页；检测到 headless 环境时自动跳过启动。

## 扩展开发

### 自定义 SPI 扩展

1. 实现扩展接口（如 `ChatModel`、`MemoryStore`、`IntentClassifier`）。
2. 在 `src/main/resources/META-INF/jam/<接口全限定名>` 中声明：

   ```properties
   my-impl=com.example.MyImpl
   ```

3. 在配置中引用名称，例如 `jam.logic.intent: my-impl`。

`ExtensionLoader` 按以下顺序扫描：`META-INF/jam/internal/` → `META-INF/jam/` → `META-INF/services/`。

### 替换默认子组件

```java
DefaultLogicEngine engine = new DefaultLogicEngine();
engine.setIntentClassifier(new MyIntentClassifier());
engine.setAnswerScorer(new MyAnswerScorer());
```

也可以通过 `jam.logic.intent`、`jam.logic.rules`、`jam.logic.context`、`jam.logic.loop`、`jam.logic.scorer` 直接指定扩展名。

### 外部插件

将插件 jar 放入 `jam.extension.dir`（默认 `./ext`），框架会创建独立的 `PluginClassLoader` 加载其中的 SPI 扩展与能力清单。

## 运行时流程

```text
JamBootstrap.start(config)
  -> ConfigValidator 校验配置
  -> ComponentAssembler 装配内核与组件
       -> 注册 ComponentInventory
       -> 加载插件与私有能力
       -> 校验必需组件
       -> 按 jam.ui.type 启动 UI
  -> JamApplication 对外提供服务

app.chat(sessionId, input[, activeFeatures])
  -> session.start（新会话）
  -> 按 activeFeatures 计算本轮 allowedTools
       -> 未激活的 ToolUi.triggered 工具从模型可见工具中移除
  -> 意图识别 / 规则校验 / 上下文构建（基于本轮可用工具）
  -> Planner -> ChatModel -> Tool 循环
  -> 打分 -> 循环决策
  -> 持久化记忆
  -> session.end
```

## 测试

```bash
# 运行全部测试
mvn test

# 只构建不测试
mvn -DskipTests package

# 运行指定模块测试
mvn -pl jam-logic,jam-ui/jam-ui-html,jam-examples/jam-example-cli -am test
```

测试覆盖：

- `jam-common`：SPI 扩展加载。
- `jam-protocol`：JSON 序列化。
- `jam-capability-loader`：能力加载、白名单、权限守卫。
- `jam-logic`：意图识别、规则、上下文裁剪、打分、循环控制、执行预算档位、投票选择、验证器。
- `jam-ui-html`：HTTP 端点（state / chat / index）、功能清单与激活参数透传。
- `jam-orchestrator`：多模型装配、`fixed`/`auto` 路由与标签评分、计划校验器。
- `jam-bootstrap`：从工具声明派生 UI 功能、配置覆盖、未激活隐藏工具。
- `jam-tool`：web_search 结果解析（JSON + Bing HTML）、maxResults、缺失参数处理、工具 UI 声明、ShellTool 命令执行与 allowlist。
- `jam-agent`：工具执行授权（approve/deny）、headless 模式（deny/allow）、沙箱级别过滤（CLOUD 隐藏 shell、LOCAL 保留 shell）、WORKSPACE 路径逃逸检测（`../`、Windows 绝对路径、深层遍历、工作区内路径放行）。
- `jam-memory`：事实写入/取代/重新激活、TTL 过期、搜索、常驻块渲染、规则分类器。
- `jam-memory-sqlite`：SQLite 持久化存储、scope 隔离、重启重建索引、三路融合评分。
- `jam-example-cli`：完整工具循环、能力动作审计、UI 自动启动、功能激活门控。

## 项目结构

```text
jam/
├── jam-common/                 # SPI、事件、通用模型
├── jam-config/                 # YAML 配置
├── jam-registry/               # 组件注册表
├── jam-monitor/                # Metrics / Tracer / Audit
├── jam-protocol/               # 序列化与传输
├── jam-proxy/                  # 代理与拦截器
├── jam-orchestrator/           # 规划、执行、反思、路由
├── jam-logic/                  # 逻辑组件与子组件
├── jam-components/
│   ├── jam-llm/                # Mock / OpenAI 兼容模型
│   ├── jam-memory/             # 记忆接口与上下文（纯接口，零外部依赖）
│   ├── jam-memory-sqlite/      # SQLite 持久化存储实现（可选）
│   ├── jam-tool/               # 工具、Skill、MCP
│   └── jam-agent/              # Agent 运行时、沙箱安全
├── jam-capability/
│   ├── jam-capability-api/     # 能力接口与权限
│   └── jam-capability-loader/  # 能力加载与守卫
├── jam-ui/
│   ├── jam-ui-api/             # UI 契约、InteractionHandler
│   ├── jam-ui-html/            # HTML 控制台
│   └── jam-ui-desktop/         # JavaFX 控制台（含交互授权对话框）
├── jam-bootstrap/              # 装配与启动
└── jam-examples/
    └── jam-example-cli/        # 可执行 Demo
```

## 已知限制

- 默认模型为 `mock`，仅用于离线演示；生产使用请配置真实模型。
- `web_search` 默认使用 Bing HTML 搜索，依赖 HTML 页面结构解析；Bing 页面结构变更可能影响结果解析。可通过 `jam.web-search.endpoint` 指向 JSON API 替代。
- 私有能力为进程内权限隔离，不提供沙箱或资源隔离。
- `shell` 工具以宿主进程权限执行命令，每次执行需用户确认授权；`LOCAL` 模式下无路径限制，`WORKSPACE` 模式限制在工作区目录内，`CLOUD` 模式下工具不可见。
- 分层记忆的语义事实抽取为 Agent 主动写入（通过 `memory_write` 工具），框架未自动从对话中提取事实。
- UI 面向单机管理场景，未内置鉴权与多租户。
- 当前为 `0.1.0-SNAPSHOT`，API 可能调整。

## 贡献

欢迎提交 Issue 与 Pull Request：

1. Fork 仓库并创建特性分支：`git checkout -b feature/my-feature`。
2. 保持现有代码风格，新增扩展点请补充 SPI 声明与单元测试。
3. 提交前运行 `mvn test` 确保全部通过。
4. PR 描述中说明变更动机、实现方式与测试结果。

## 许可证

当前仓库尚未包含 `LICENSE` 文件。如需开源发布，建议补充 Apache-2.0 或 MIT 许可证，并在本节同步更新。
