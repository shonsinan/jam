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
- [循环韧性（重试、降级与停滞检测）](#循环韧性重试降级与停滞检测)
- [上下文成本控制](#上下文成本控制)
- [用量账本与轨迹落盘](#用量账本与轨迹落盘)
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
- **逻辑组件**：意图识别 → 任务规则 → 上下文管理 → 循环控制 → 答案打分，每个环节都是可替换子组件。支持 LLM 驱动的语义意图识别、LLM 答案评分、事实一致性验证与自适应循环控制。
- **工具并行执行**：模型一次返回多个 tool_call 时自动并行执行（`CompletableFuture`），按原始顺序收集结果，降低多工具场景延迟。
- **Plan 驱动执行**：`plan-driven: true` 时按 Plan 步骤顺序执行（think → tool → respond），Plan 从"建议性路标"变为"控制流"。
- **循环内上下文刷新**：`context-refresh-interval` 每隔 N 步重建上下文，让模型看到循环中发现的新信息。
- **自动事实抽取**：`auto-fact-extraction: true` 时每次对话结束后自动用 LLM 提取语义事实写入记忆，跨会话积累知识。
- **知识感知上下文**：`KnowledgeAwareContextManager` 在上下文构建时自动预检索知识库 Top 3 片段注入，不依赖模型自觉调用 `knowledge_search`。
- **多模型与自动路由**：一个 Agent 可装配多个模型配置，`routing.mode=auto` 时按标签（fast/reasoning/tool-use/long-context 等）、意图与上下文估算逐轮选择模型。
- **工具生态**：内置工具（calculator、weather、web_search、shell、memory_write/search/forget）、YAML Skill、HTTP JSON-RPC MCP、私有能力动作。
- **工具契约与权限**：统一 Invoker 在执行前校验类型、必填、枚举、额外字段、默认值与互斥参数；错误分为给模型的 `suggestion` 和给人的 `detail`。工具可声明 `read`/`write`/`irreversible` 副作用档位，会话工具权限上限默认 `read`；非只读工具必须声明幂等，同一个 `idempotencyKey` 的成功调用只执行一次。
- **交互式授权**：Agent 执行需要授权的工具（如 shell）前弹出确认对话框，用户可批准或拒绝；headless 模式下默认拒绝，可通过 `headless-approval-policy` 配置放行。
- **三级沙箱安全**：`LOCAL`（全盘访问）、`WORKSPACE`（限制工作区目录，检测路径逃逸）、`CLOUD`（隐藏 shell 工具，零文件访问），通过 YAML 配置切换。
- **循环韧性**：瞬时故障（连接重置/超时/502/503/429）按指数退避+抖动自动重试，永久错误不重试；重试耗尽自动降级到备用模型；连续重复的工具结果触发停滞检测，以 `no_progress` 提前退出；模型返回非法 JSON 参数时回喂解析错误助其自纠。
- **运行可观测**：会话级用量账本逐轮累计输入/输出/缓存读写 token，核算缓存命中率与加权成本并发布 `cache.usage` 事件；`trace-file` 开启 JSONL 轨迹落盘，每个事件一行、逐行刷写，中断不丢已记录事件。
- **上下文成本控制**：超长工具结果自动截断、全文外置到记忆存储并留下召回指针；被裁剪的记忆同样附带 `memory_search` 召回指引；工具数量超阈值时启用 stub 延迟加载，完整参数定义在首次调用时才注入历史尾部，保持前缀稳定。
- **全局时间预算**：`total-timeout-seconds` 限制单次对话总时长，耗尽后以 `timeout_budget` 可控退出；默认 0 为不限制。
- **知识库检索与文档导入**：支持 `md`/`txt`/`log`/`json`，类路径存在 PDFBox、POI 时可解析 `pdf`/`docx`/`xlsx`；可按目录批量导入，也可通过 `knowledge_ingest` 给 Agent 一个文件路径按需导入。文本切块后持久化到 SQLite，`knowledge_search` 按稠密向量+关键词覆盖融合检索，命中片段带引用编号与相关度提示。
- **分层记忆**：语义事实（PREFERENCE/DECISION/CONSTRAINT，TTL 90/180/365 天）、情景事件、会话窗口；事实取代链与重新激活；规则分类器；常驻记忆块按 token 预算注入上下文；支持 SQLite 持久化存储。
- **执行预算**：按任务难度分档（easy/medium/hard → 候选 2/4/8），无工具调用首步支持 best-of-N 多数投票；规则验证器检查答案并触发最多 2 轮修订；计划结构校验器。
- **工具自描述 UI**：工具通过 `Tool.ui()` 声明展示文字、icon、位置与激活方式，UI 加载工具后动态渲染；`jam.ui.features` 仅用于覆盖展示字段。
- **私有能力安全模型**：权限清单 + 白名单 + 审计 + 方法级权限校验，不做进程沙箱。
- **会话与事件**：`session.start`、`before.model.call`、`after.model.call`、`tool.after`、`session.end`、`logic.decision`（含 `intent`/`rules`/`budget`/`plan`/`model`/`loop`/`verify`/`selection`/`context_refresh`/`fact_extraction` 阶段）、`interaction`、`model_retry`、`model_error`、`model_fallback`、`cache.usage`。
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
| `jam-components/jam-knowledge` | 知识库：可扩展文档解析、切块、SQLite 存储、混合检索、`knowledge_search`/`knowledge_ingest` 工具 |
| `jam-components/jam-tool` | `ToolInvoker`、内置工具、`ToolUi` 功能声明、Skill、MCP |
| `jam-components/jam-agent` | `AgentRuntime`、`AgentDefinition`、`AgentSession`、`SandboxLevel` |
| `jam-logic` | 逻辑组件、8 个子组件（意图/规则/上下文/循环/打分/验证器/事实抽取/逻辑引擎）、执行预算 |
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
        - knowledge_search
        - knowledge_ingest
      tool-permission: read       # 会话工具权限上限：read | write | irreversible
      max-steps: 8
      stall-limit: 2              # 连续 N 步工具结果相同则以 no_progress 退出，0 关闭
      total-timeout-seconds: 0    # 单次对话全局时间预算（秒），0 为不限制
      trace-file: ""              # JSONL 轨迹落盘文件，空为关闭
      tool-result-max-chars: 4000 # 单条工具结果入上下文上限，超出截断并外置到记忆
      tool-stub-threshold: 0      # 工具数超过该值时，超出的以 stub 进前缀，首调时注入完整定义
      plan-driven: false           # Plan 驱动执行：true 时按步骤顺序执行，false 时 Plan 作路标
      context-refresh-interval: 0  # 循环内每 N 步重建上下文，0 关闭
      auto-fact-extraction: false  # 会话结束后自动提取语义事实写入记忆
      capabilities:
        - workspace
  logic:
    enabled: true
    engine: default
    intent: rule                 # rule（关键词匹配）| llm（LLM 语义识别）
    rules: default
    context: default             # default | knowledge-aware（自动预检索知识库）
    loop: default                # default | adaptive（断路器+策略提示）
    scorer: default              # default | llm（LLM 答案评分）
    verifier: default            # default | fact-consistency（事实一致性验证）
    fact-extractor: default      # 会话结束后提取记忆事实的实现名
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
  knowledge:
    enabled: false            # 开启知识库存储、目录导入与检索
    dir: ""                   # 启动时批量导入的文档目录
    db-path: ""               # SQLite 路径，空为系统临时目录/jam-knowledge.sqlite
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
| `jam.agent.default.tools` | Agent 可见工具白名单 |
| `jam.agent.default.tool-permission` | 会话工具权限上限：`read`（默认）、`write`、`irreversible`；低于工具声明档位的调用在执行前被拦截 |
| `jam.agent.default.stall-limit` | 停滞检测：连续 N 步工具结果完全相同则以 `no_progress` 提前退出，默认 2，0 关闭 |
| `jam.agent.default.total-timeout-seconds` | 单次对话全局时间预算（秒），耗尽以 `timeout_budget` 退出，默认 0（不限制） |
| `jam.agent.default.trace-file` | JSONL 轨迹落盘文件路径（每事件一行、逐行刷写），空为关闭 |
| `jam.agent.default.tool-result-max-chars` | 单条工具结果入上下文的字符上限（默认 4000），超出截断并外置到记忆存储，0 关闭外置 |
| `jam.agent.default.tool-stub-threshold` | 工具 stub 延迟加载阈值：工具数超过该值时超出的以 stub 进前缀，首次调用时注入完整定义，默认 0（关闭） |
| `jam.agent.default.sandbox-level` | 沙箱安全级别：`local`（全盘访问）、`workspace`（工作区限制）、`cloud`（无文件访问） |
| `jam.agent.default.workspace-dir` | 工作区根目录（workspace 模式下限制 shell 的 cwd） |
| `jam.agent.default.headless-approval-policy` | headless 模式下需要授权的工具策略：`deny`（默认阻止）、`allow`（放行） |
| `jam.agent.default.plan-driven` | Plan 驱动执行模式：`true` 时按 Plan 步骤顺序执行（think/tool/respond），默认 `false`（Plan 作为提示路标） |
| `jam.agent.default.context-refresh-interval` | 循环内上下文刷新间隔：每 N 步重建上下文，默认 0（关闭） |
| `jam.agent.default.auto-fact-extraction` | 会话结束后自动提取语义事实写入记忆，默认 `false` |
| `jam.agent.default.models` | 额外模型配置：id、provider、name、tags、context-window、priority |
| `jam.agent.default.routing.mode` | `fixed` 固定默认模型；`auto` 按标签自动选择 |
| `jam.agent.default.routing.fallback` | auto 无可用模型时回退的模型 id |
| `jam.agent.default.routing.long-context-threshold` | 触发 `long-context` 加权的估算 token 阈值 |
| `jam.logic.*` | 逻辑组件开关、引擎与各子组件实现名（intent/rules/context/loop/scorer/verifier/fact-extractor）、打分阈值、上下文窗口 |
| `jam.logic.execution.*` | 执行预算：mode（single/auto）、max-actions、max-revisions、候选档位 |
| `jam.memory.*` | 分层记忆：enabled、scope、resident-budget（常驻块 token 预算）、window |
| `jam.knowledge.*` | 知识库：enabled（默认关）、dir（启动导入的文档目录）、db-path（SQLite 路径） |
| `jam.capability.mode` | `PERMISSIVE` 加载全部能力；`STRICT` 仅加载白名单 |
| `jam.capability.enabled` | 能力子系统开关，`false` 整块跳过 CapabilityLoader 与 CapabilityHost，默认 `true` |
| `jam.capability.audit.sink` | 审计输出目标 |
| `jam.skills.root` | SKILL.md 目录技能的根目录，空为不启用目录技能 |
| `jam.skills.mode` | SKILL.md 解析模式：`lenient`（默认，社区技能宽松降级）或 `strict`（按 spec 严格校验拒载） |
| `jam.skills.python` | `run_skill_script` 调用的 Python 解释器路径，默认 `python` |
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

其他组件（`config`、`audit`、`metrics`、`tracer`、`plugin-loader`、`tool.registry`、`orchestrator.*`、`capability.*`、`logic.*`、`ui.*`、`logic.answerSelector`、`logic.executionPolicy`、`logic.factExtractor`）会以 `active` / `disabled` / `skipped` 状态出现在组件清单中。

**可选能力开关**：以下能力可通过配置关闭，关闭后对应组件不装配、不出现在工具列表中：

| 能力 | 开关 | 关闭效果 |
| --- | --- | --- |
| 知识库 | `jam.knowledge.enabled: false` | 不创建 KnowledgeStore，不注册知识检索工具 |
| 逻辑引擎 | `jam.logic.enabled: false` | 不装配 IntentClassifier / RuleEngine / LoopController 等，Agent 直接走模型循环 |
| 能力子系统 | `jam.capability.enabled: false` | 不加载 CapabilityLoader / CapabilityHost，无私有能力动作 |
| 目录技能 | `jam.skills.root` 留空 | 不注册 load_skill / read_skill_resource / run_skill_script |
| MCP Server | `jam.mcp.servers` 留空 | 不注册 MCP 工具 |
| 轨迹落盘 | `jam.agent.default.trace-file` 留空 | 不启动 JsonlTraceExporter |
| UI | `jam.ui.type: none` | 不启动任何 UI |

**可选模块依赖**：`jam-knowledge` 和 `jam-capability-loader` 在 `jam-bootstrap` 中标记为 `<optional>`，下游项目不引入这两个 jar 即自动无该能力——classpath 上没有就没有。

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

| 子组件 | 默认实现 | 可选 LLM 增强 | 职责 |
| --- | --- | --- | --- |
| `IntentClassifier` | `RuleIntentClassifier`（`rule`） | `LlmIntentClassifier`（`llm`） | 识别意图（问候、问答、工具任务、记忆写入/查询、总结）并抽取实体 |
| `TaskRuleEngine` | `DefaultTaskRuleEngine` | — | 输入校验、工具可用性校验、步数预算 |
| `ContextManager` | `DefaultContextManager`（`default`） | `KnowledgeAwareContextManager`（`knowledge-aware`） | 组装系统提示、意图提示、记忆窗口并裁剪上下文；增强版自动预检索知识库 |
| `LoopController` | `DefaultLoopController`（`default`） | `AdaptiveLoopController`（`adaptive`） | 根据步数、工具调用、错误与答案分数决定继续或停止；增强版含断路器与策略提示 |
| `AnswerScorer` | `DefaultAnswerScorer`（`default`） | `LlmAnswerScorer`（`llm`） | 基于非空、工具证据、词元重叠、错误信号给答案打分；LLM 版评估相关性/准确性/幻觉/完整性 |
| `Verifier` | `DefaultVerifier`（`default`） | `FactConsistencyVerifier`（`fact-consistency`） | 规则检查答案标记；增强版用 LLM 检查答案与工具结果的事实一致性 |
| `FactExtractor` | `LlmFactExtractor`（`default`） | — | 会话结束后用 LLM 自动提取 PREFERENCE/DECISION/CONSTRAINT 事实写入记忆 |
| `LogicEngine` | `DefaultLogicEngine` | — | 聚合以上子组件，供 `AgentRuntime` 调用 |

思考流程与 `DefaultAgentRuntime` 的集成方式：

```text
用户输入
  -> LogicEngine.classify(input)          识别意图与实体
  -> LogicEngine.applyRules(TaskContext)  规则校验，必要时拒绝或收紧步数
  -> LogicEngine.manageContext(...)       构建带意图提示与记忆窗口的消息
  -> Planner 生成 Plan
       -> plan-driven=true: 按 Plan 步骤顺序执行（think/tool/respond）
       -> plan-driven=false: Plan 注入 system prompt，进入模型循环
  -> ChatModel / Tool 循环（多 tool_call 并行执行，每 N 步刷新上下文）
  -> LogicEngine.score(ScoreRequest)      对当前答案打分
  -> Verifier.verify(...)                 验证答案质量与事实一致性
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

### 知识库：文档解析、导入与检索

知识库导入采用“文件路径 → 解析纯文本 → 切块 → 持久化 → 建索引”的流程。原始文件不入库，SQLite 的 `documents` 表保存标题、来源路径和导入时间，`chunks` 表保存片段编号、来源、顺序与文本；启动时从已持久化片段重建内存词项和向量索引。

```text
本地文件路径
  -> ParserRegistry 按扩展名选择 DocumentParser
  -> 提取纯文本
  -> DocumentChunker（约 500 字符/片，重叠 60 字符）
  -> SQLite 持久化 + 内存索引
  -> knowledge_search（稠密向量 0.3 + 关键词覆盖 0.7）
```

内置纯文本解析支持 `md`、`txt`、`log`、`json`。PDFBox 在类路径时自动注册 `pdf` 解析器，POI OOXML 在类路径时自动注册 `docx` 和 `xlsx` 解析器；两种库在 `jam-knowledge` 中均为可选依赖，不使用复杂文档时不会强制引入。`jam-example-cli` 已带上解析依赖，可直接体验。

| 导入方式 | 用法 |
| --- | --- |
| 启动目录导入 | 配置 `jam.knowledge.dir`，启动时导入目录中已支持格式的文件 |
| Agent 按需导入 | 将 `knowledge_ingest` 加入工具白名单，对话中提供文件路径；该工具需激活并逐次授权 |
| Java/UI 调用 | `JamApplication.importKnowledgeDocument(path)`，或 `UiContext.importKnowledgeDocument(path)` |
| HTTP 调用 | `POST /api/knowledge/import`，请求体 `{"path":"D:\\docs\\manual.pdf"}` |

同一路径重复导入会替换旧片段，避免产生重复文档。`JamApplication.knowledgeSupportedExtensions()`、`knowledgeChunkCount()` 及对应 `UiContext` 方法可供 UI 查询当前能力和片段数；`/api/state` 同时返回 `knowledgeExtensions`、`knowledgeChunks`。

新增格式只需实现 `DocumentParser` 并通过 `ParserRegistry.register(...)` 注册。解析器只负责把文件转换为文本，切块、存储和检索无需重复实现。当前实现提取 PDF/Office 文本，不包含 OCR、扫描件识别或复杂版面还原。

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

## 循环韧性（重试、降级与停滞检测）

Agent 循环对常见故障有显式处置，不会中途崩溃或无限空转：

**模型调用重试**：异常按"同样的请求再发一次，结果是否可能不同"分类——

| 类别 | 判定 | 处置 |
|------|------|------|
| 瞬时故障 | 连接重置、超时、HTTP 429/502/503 | 最多重试 2 次，指数退避（500ms 起倍增）+ 30% 抖动 |
| 永久故障 | HTTP 400/401/403 等 | 不重试，直接判定失败 |

重试与失败均发布事件（`model_retry` 带 attempt 与 delayMs、`model_error`）；重试耗尽后以 `finishReason=model_error` 可控退出，轨迹完整保留。

**失败降级**：重试耗尽后若配置了 `routing.fallback` 且备用模型不同于当前模型，自动切换备用模型重试（发布 `model_fallback` 事件）；全局时间预算已耗尽时不再降级。

**停滞检测**：循环逐轮记录工具结果签名（工具名+输出），连续 `stall-limit` 步完全相同说明任务无进展，以 `finishReason=no_progress` 提前退出，不再空耗步数预算。工具结果不同则视为仍在推进，不误判。

**脏参数回喂**：模型返回的工具参数不是合法 JSON 时，解析错误作为工具执行错误回填（带字段级错误详情），模型可在下一轮自行修正，循环不中断。

**全局时间预算**：`total-timeout-seconds` 限制单次对话总时长（单调时钟计量），耗尽后以 `finishReason=timeout_budget` 退出；默认 0 为不限制。

## 上下文成本控制

**长结果外置**：单条工具结果超过 `tool-result-max-chars`（默认 4000 字符）时，全文写入记忆存储，上下文中只保留截断头部加一条召回指针（指引模型调用 `memory_search` 取回完整内容）——截断不丢信息。

**裁剪指针**：初始记忆窗口被裁剪时，上下文同样留下带召回路径的指针，而非默默丢弃。

**工具 stub 延迟加载**：工具数量超过 `tool-stub-threshold` 时，超出的工具仅以 stub（名称+一句话描述+空 schema）进入工具声明，缩小静态前缀；模型首次调用某 stub 工具时，完整参数定义注入到历史尾部并请模型重新调用，前缀字节保持不变（对提示缓存友好）。

## 用量账本与轨迹落盘

**会话用量账本**：逐轮累计输入/输出/缓存读取/缓存写入四类 token，核算缓存命中率（缓存读取 ÷ 总输入）与加权成本（新输入 ×1 + 缓存读取 ×0.1 + 缓存写入 ×1.25）。每轮发布 `cache.usage` 事件，会话结束输出汇总日志。缓存命中字段同时兼容 `prompt_tokens_details.cached_tokens`（OpenAI 风格）与 `prompt_cache_hit_tokens`（DeepSeek 风格）。

**JSONL 轨迹**：配置 `trace-file` 后，事件总线上的全部事件（含 `model_retry`、`model_fallback`、`cache.usage` 等）按行追加写入、逐行刷盘，进程中断时已落盘行完整可用，可按行解析复盘任意一次运行。

## 工具与私有能力

### 内置工具、Skill 与 MCP

- **内置工具**：`calculator`、`weather`、`web_search`、`shell`、`memory_write`/`memory_search`/`memory_forget`、`knowledge_search`/`knowledge_ingest`（后两者需启用知识库）。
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

- **MCP（宿主侧客户端）**：jam 定位为 MCP 宿主，只实现客户端，不暴露 MCP 服务端。连接远程 Server 时优先发 `server/discover` 无状态探测，服务端不认识该方法时自动回退旧版 `initialize` 握手并按应答协商协议版本（支持 2026-07-28 / 2025-11-25）。每个请求自描述：身份信息放 `params._meta`（协议版本 + clientInfo + clientCapabilities），路由信息放 `MCP-Protocol-Version` / `Mcp-Method` / `Mcp-Name` 请求头，网关仅凭头部即可路由。`tools/call` 的业务错误以 `isError=true` 映射为 `ToolResult.error`，与协议错误分离。远程工具按 `annotations.readOnlyHint`/`destructiveHint` 映射权限档位。

  ```bash
  -Djam.mcp.endpoint=http://127.0.0.1:3000/mcp
  -Djam.mcp.api-key=...
  -Djam.mcp.protocol-version=2026-07-28   # 可选，默认最新支持版本
  -Djam.mcp.client-name=my-agent          # 可选，客户端身份
  # 或环境变量 JAM_MCP_ENDPOINT / JAM_MCP_API_KEY / JAM_MCP_PROTOCOL_VERSION
  ```

- **多 Server 与同名冲突**：`jam.mcp.servers` 支持配置多个远程 Server，每项含 `id`（命名空间）、`endpoint`、`api-key`、`protocol-version`；未配置时回退上述单 Server 属性。

  ```yaml
  jam:
    mcp:
      servers:
        - id: asset
          endpoint: http://127.0.0.1:3001/mcp
          api-key: ${ASSET_MCP_KEY}
        - id: inspect
          endpoint: http://127.0.0.1:3002/mcp
  ```

  不同 Server 暴露同名工具时，冲突名只以限定名 `namespace.tool`（如 `asset.get_summary`）暴露给模型与目录；直接调裸名会被拒绝，错误建议列出全部限定名候选。限定名只存在于暴露层，转发给服务端时永远使用裸名，远程 Server 无需感知命名空间。无冲突的工具名不受影响，白名单同时认裸名与限定名。单个 Server 不可达时降级为空清单（记录告警），不影响其他 Server 注册。

- **清单 TTL 缓存**：每个 Server 的 `tools/list` 可声明 `ttlMs`（清单能信多久）与 `cacheScope`。新鲜期内读取不触上游；第一个越过过期点的读取懒刷新，Invoker 随之重建目录索引；刷新失败回落旧清单，失败重试按秒级退避，不每次阻塞在网络超时上。`cacheScope: private` 的清单不复用缓存副本，每次读取回源（jam 只有一个目录消费方，按保守语义处理）；未声明 `ttlMs` 时按客户端默认 60 秒缓存。

- **令牌不出客户端**：`api-key` 只出现在发往对应 Server 的 `Authorization` 头里。所有离开客户端的内容——调用结果、工具清单（名称/描述/入参 Schema）、协议错误消息——出口前逐字扫描所持有令牌，命中即替换为 `[REDACTED]`，替换次数计入 `McpClient.scrubHits()` 运维记录；模型可见面 0 命中。

### 工具契约、权限与幂等

所有工具调用都经过 `DefaultToolInvoker`，Agent 循环、私有能力 `AgentControl.invokeTool` 和直接编程调用共享同一套参数、权限与幂等检查。

**描述**：普通工具继续使用一句话描述。同域工具容易混淆时，可用 `ToolDescription` 声明“用途、何时用、何时不用、参数语义、返回结构、错误含义”六段，注册时统一渲染。手写描述与六段模板不能同时提供，否则注册失败。内置的记忆与知识库检索工具已使用该模板，重点写明“何时不用”来排除近邻工具。

**参数契约**：`parametersJson` 不再只是给模型看的声明，调用前会强制检查：

- 对象属性类型（`string`/`integer`/`number`/`boolean`/`object`/`array`/`null`）、`required` 与数组 `items`。
- `enum` 取值、`default` 注入、`additionalProperties=false`；未声明可选参数默认值会在注册时失败，`idempotencyKey` 为保留信封参数可例外。
- `oneOf` 必须恰好匹配一个分支，`allOf` 必须全部匹配，支持互斥参数组。
- 额外字段、类型错误、枚举越界和互斥冲突都会阻止业务函数执行，并返回字段路径、正确类型示例与修正动作。

当前实现覆盖工具契约常用子集，不等同于完整 JSON Schema 2020-12；`pattern`、数值区间等未实现。

**两套错误消息**：`ToolResult` 在 `ok/error` 之外增加 `suggestion` 与 `detail`。`suggestion` 随 `error` 回喂模型，指出具体字段和修正方法；`detail` 只保留在结果对象与日志中供人排查。工具抛出的未捕获异常由 Invoker 统一包装，模型无需处理协议异常。

**三档权限**：工具通过 `ToolDescriptor` 声明副作用档位：

| 档位 | 含义 | 内置示例 |
| --- | --- | --- |
| `read` | 只读，无副作用；也是未声明工具的默认档位 | calculator、weather、web_search、memory_search、knowledge_search |
| `write` | 可覆盖或可撤销的写入 | memory_write、knowledge_ingest |
| `irreversible` | 不可撤销 | shell、memory_forget |

调用前比较“工具所需档位”和“会话工具权限上限”，不足时直接拦截并返回所需档位、当前上限与提升方式。这里的“上限”不是 token 额度，也不是可调用次数，不会逐次扣减；它只约束一个会话允许工具产生多大的副作用。

| 使用场景 | 建议配置 | 说明 |
| --- | --- | --- |
| 普通问答、查询、文档检索 | `read` | 只允许计算和查询，是最小权限默认值 |
| 长期记忆、知识库导入、可覆盖写入 | `write` | 允许可恢复或重复导入不会产生新增副作用的操作 |
| shell、删除记忆、删除附件等操作 | `irreversible` | 操作可能不可撤销，应只授予受信任会话 |

会话上限通常由部署方通过 YAML 初始化；应用代码也可以基于用户角色或业务条件在 `AgentRequest` 中提升，提升保存在当前 `AgentSession` 后续轮次。该配置不随 `userId` 自动变化，是否把用户身份映射为权限等级由上层应用决定。

```yaml
jam:
  agent:
    default:
      tool-permission: read   # 安全默认；按需提升为 write 或 irreversible
```

编程调用可对单个请求覆盖，并在当前 `AgentSession` 后续轮次保持：

```java
AgentRequest request = AgentRequest.of("删除附件")
        .withToolPermission(ToolPermission.IRREVERSIBLE);
```

会话工具权限上限独立于功能激活、单次人工授权和文件沙箱：`approvalRequired` 确认只表示“允许本次工具执行”，不会改变当前会话权限；权限不足时 Invoker 在执行前拦截，并让模型收到包含提升方式的 `suggestion`。当前版本暂不支持在对话中通过确认框直接提升会话权限，也不提供对应的 UI 按钮或 HTTP 提权端点；上层应用必须通过配置或 `AgentRequest` 显式授予。后续若增加对话内提权，应单独引入允许范围和 `irreversible` 单独确认策略。

**幂等**：`write` 与 `irreversible` 工具必须声明 `idempotent=true`，否则注册失败，防止未来重试机制重复制造副作用。调用参数可带保留键 `idempotencyKey`；Invoker 在业务调用前剥离该键，并按 `会话 + 工具 + 幂等键` 缓存成功结果。同键重复调用直接返回首次结果，不会再次执行工具；失败结果不缓存，便于修正后重试。缓存位于进程内存，生命周期与 Invoker 相同。

Skill 清单可声明 `permission` 与 `idempotent`。MCP 工具按标准 `annotations.readOnlyHint`、`destructiveHint` 映射档位，未提供提示的非只读工具按 `write` 处理；因此远程 Schema 同样需要为可选参数声明默认值。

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
| `/api/state` | GET | 应用名、组件清单、能力清单、工具声明的功能清单、知识库片段数与支持的格式 |
| `/api/chat` | POST | `{"sessionId":"default","input":"...","features":["web_search"]}` |
| `/api/action` | POST | `{"capabilityId":"workspace","action":"summarizeWorkspace","arguments":{}}` |
| `/api/knowledge/import` | POST | `{"path":"D:\\docs\\manual.pdf"}`，解析并导入知识库，返回结果与片段数 |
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

### SPI 扩展点一览

jam 通过 `@SPI` 注解 + `ExtensionLoader` 实现 Dubbo 风格的扩展机制。`ExtensionLoader` 按以下顺序扫描：`META-INF/jam/internal/` → `META-INF/jam/` → `META-INF/services/`。以下 28 个扩展点全部可替换：

| 扩展点 | 默认实现 | 模块 | 配置项 / 说明 |
| --- | --- | --- | --- |
| `AgentRuntime` | `DefaultAgentRuntime` | jam-agent | `configure(Map)` 批量注入全部依赖 |
| `ToolInvoker` | `DefaultToolInvoker` | jam-tool | `setToolProviders` / `setAllowedTools` 接口方法 |
| `ToolProvider` | 无（多实现并存） | jam-tool | SPI 自动发现全部注册实现；`configure(Map)` 注入依赖 |
| `MemoryStore` | `in-memory` | jam-memory | `jam.memory.store` |
| `ContextAssembler` | `default` | jam-memory | — |
| `ChatModel` | 无 | jam-llm | 由 `LlmProvider` 创建 |
| `LlmProvider` | `openai` | jam-llm | `jam.agent.default.model.provider` |
| `Planner` | `simple` | jam-orchestrator | — |
| `ActionExecutor` | `default` | jam-orchestrator | — |
| `Reflector` | `default` | jam-orchestrator | — |
| `AgentRouter` | `default` | jam-orchestrator | `jam.agent.default.routing.mode` |
| `LogicEngine` | `default` | jam-logic | `jam.logic.engine`；`jam.logic.enabled: false` 整块跳过 |
| `IntentClassifier` | `rule` | jam-logic | `jam.logic.intent`；可选 `llm`（LLM 语义识别） |
| `TaskRuleEngine` | `default` | jam-logic | `jam.logic.rules` |
| `ContextManager` | `default` | jam-logic | `jam.logic.context`；可选 `knowledge-aware`（知识预检索） |
| `LoopController` | `default` | jam-logic | `jam.logic.loop`；可选 `adaptive`（断路器+策略提示） |
| `AnswerScorer` | `default` | jam-logic | `jam.logic.scorer`；可选 `llm`（LLM 评分） |
| `Verifier` | `default` | jam-logic | `jam.logic.verifier`；可选 `fact-consistency`（事实一致性验证） |
| `FactExtractor` | `default` | jam-logic | `jam.logic.fact-extractor`；`configure(Map)` 注入 chatModel |
| `AnswerSelector` | `vote` | jam-logic | SPI 自动发现 |
| `ExecutionPolicy` | `default` | jam-logic | SPI 自动发现，`configure(Map)` 接收执行参数 |
| `UiProvider` | 无 | jam-ui-api | `jam.ui.type` |
| `AuditSink` | `logging` | jam-monitor | `jam.capability.audit.sink` |
| `MetricsCollector` | `simple` | jam-monitor | `jam.monitor.metrics` |
| `Tracer` | `noop` | jam-monitor | `jam.monitor.tracer` |
| `Transport` | `http` | jam-protocol | — |
| `Serializer` | `json` | jam-protocol | — |
| `AgentCapability` | 无 | jam-capability-api | 插件 classloader 加载 |

### 注册自定义扩展

1. 实现扩展接口。
2. 在 `src/main/resources/META-INF/jam/<接口全限定名>` 中声明：

   ```properties
   my-impl=com.example.MyImpl
   ```

3. 对于有配置项的扩展，在 YAML 中指定名称，例如 `jam.logic.intent: my-impl`。`ToolProvider`、`AnswerSelector`、`ExecutionPolicy` 等无配置项的扩展点会自动发现全部注册实现。

### ToolProvider 自动发现

`ToolProvider` 标注了 `@SPI`，装配器启动时通过 `ExtensionLoader.getSupportedExtensions()` 遍历所有注册实现并自动加入工具注册表。开发者只需把自己的实现注册到 `META-INF/jam/io.jam.tool.ToolProvider`，无需修改装配代码。

如果 Provider 需要运行时依赖（如 `MemoryStore`），实现 `configure(Map<String, Object>)` 方法从组件 map 中取：

```java
public class MyProvider implements ToolProvider {
    private MemoryStore store;

    @Override
    public void configure(Map<String, Object> components) {
        Object memory = components.get("memoryStore");
        if (memory instanceof MemoryStore ms) {
            this.store = ms;
        }
    }

    @Override
    public String name() { return "my"; }

    @Override
    public List<Tool> tools() { /* ... */ }
}
```

组件 map 在装配时填充，当前包含的 key：`memoryStore`、`contextAssembler`、`config`、`chatModel`、`modelOptions`、`knowledgeStore`、`toolInvoker`、`eventBus`、`definition`、`planner`、`actionExecutor`、`reflector`、`router`、`models`、`modelProfiles`、`verifier`、`answerSelector`、`executionPolicy`、`logicEngine`、`factExtractor`。

### AgentRuntime 与 ToolInvoker 的替换

这两个核心接口通过 `configure(Map)` / `setToolProviders` / `setAllowedTools` 方法完成依赖注入，装配器不转型为具体类。替换实现只需：

1. 实现 `AgentRuntime`（或 `ToolInvoker`）接口。
2. 注册到 `META-INF/jam/io.jam.agent.AgentRuntime`（或 `io.jam.tool.ToolInvoker`）。
3. 在配置中指定名称，或覆盖默认实现名。

`DefaultAgentRuntime.configure(Map)` 从组件 map 取 16 个组件 + 4 个配置标量（`longContextThreshold`、`fallbackModel`、`memoryScope`、`residentBudget`），自定义实现可以按需取用。

### 替换逻辑子组件

逻辑引擎的子组件全部走 SPI，可以单独替换：

```yaml
jam:
  logic:
    intent: my-intent-classifier
    rules: my-rule-engine
    context: my-context-manager
    loop: my-loop-controller
    scorer: my-answer-scorer
    verifier: my-verifier
    fact-extractor: my-fact-extractor
```

也可以通过 `jam.logic.enabled: false` 整块关闭逻辑引擎。

### 外部插件

将插件 jar 放入 `jam.extension.dir`（默认 `./ext`），框架会创建独立的 `PluginClassLoader` 加载其中的 SPI 扩展与能力清单。

## 运行时流程

```text
JamBootstrap.start(config)
  -> ConfigValidator 校验配置
  -> ComponentAssembler 装配内核与组件
       -> 构建 component map（内存、上下文、配置、chatModel、modelOptions、knowledgeStore）
       -> SPI 自动发现 ToolProvider，configure() 注入依赖
       -> SPI 加载 ToolInvoker，setToolProviders / setAllowedTools
       -> SPI 加载 Planner / ActionExecutor / Reflector / Router / Verifier
       -> SPI 加载 AnswerSelector / ExecutionPolicy
       -> SPI 加载 AgentRuntime，configure(Map) 批量注入全部依赖
       -> 条件装配：知识库 / 逻辑引擎 / 能力子系统 / 目录技能 / MCP / 轨迹 / UI
       -> 逻辑引擎装配：SPI 加载各子组件 + FactExtractor，configure() 注入 chatModel
       -> runtime.configure() 二次注入 logicEngine / factExtractor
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
  -> Planner 生成 Plan
       -> plan-driven=true 时：按 Plan 步骤顺序执行（think/tool/respond）
       -> plan-driven=false 时：Plan 注入 system prompt，进入模型循环
  -> 模型循环：ChatModel -> Tool（并行执行多 tool_call）
       -> 每 context-refresh-interval 步重建上下文
  -> 打分 -> 验证 -> 循环决策
  -> 持久化记忆
  -> session.end
  -> auto-fact-extraction=true 时：提取语义事实写入 MemoryStore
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
- `jam-logic`：意图识别、规则、上下文裁剪、打分、循环控制、执行预算档位、投票选择、验证器、LlmFactExtractor（JSON 解析、降级、空值过滤、代码块剥离）。
- `jam-ui-html`：HTTP 端点（state / chat / knowledge import / index）、功能清单与激活参数透传。
- `jam-orchestrator`：多模型装配、`fixed`/`auto` 路由与标签评分、计划校验器。
- `jam-bootstrap`：从工具声明派生 UI 功能、配置覆盖、未激活隐藏工具、YAML 多 MCP Server 装配限定名路由冒烟、全接口装配零强转型（AgentRuntime/ToolInvoker 走 SPI + configure）、可选能力条件装配（知识库/逻辑引擎/能力子系统/目录技能）、AnswerSelector/ExecutionPolicy SPI 化、FactExtractor SPI 化与 configure 注入。
- `jam-tool`：web_search 结果解析（JSON + Bing HTML）、maxResults、缺失参数处理、工具 UI 声明、ShellTool 命令执行与 allowlist、六段描述冲突、严格参数校验与默认值、字段级纠错建议、三档权限矩阵、非只读工具幂等声明、同键调用去重、MCP 客户端协议（discover 优先与旧握手回退、`_meta` 身份与路由头、版本协商、业务错误映射）、双 Server 同名冲突限定名路由（裸名拒绝带候选、转发恒用裸名、权限档位保留）、MCP 清单 TTL 缓存（新鲜期不触上游、过期懒刷新、失败回落旧清单与重试退避、private 不复用、默认 TTL 兜底、过期后 Invoker 重建索引）、出口令牌清扫（调用结果/清单/协议错误 0 命中与命中计数）、SKILL.md 目录技能（严格/宽松双模式解析、两级发现、渐进披露三工具条件注册、四道闸、安装器与 zip-slip 防护）、YAML 技能加载失败隔离与校验降级、ToolProvider/ToolInvoker SPI 化与接口注入。
- `jam-agent`：工具执行授权（approve/deny）、headless 模式（deny/allow）、沙箱级别过滤（CLOUD 隐藏 shell、LOCAL 保留 shell）、WORKSPACE 路径逃逸检测（`../`、Windows 绝对路径、深层遍历、工作区内路径放行）、会话工具权限上限默认只读与显式授权跨轮保持、停滞检测（重复结果退出/不同结果不误判）、脏参数回喂、模型重试（瞬时重试/永久不重试/耗尽可控退出）、失败降级与预算闸门、全局时间预算、长结果外置与召回指针、stub 延迟加载、JSONL 轨迹落盘、会话用量账本、**工具并行执行**（多 tool_call 并行、结果顺序保持、单工具直接执行、部分失败容错、需审批工具并行）、**Plan 驱动执行**（单步 respond、多步 think/tool/respond、思考步骤系统消息、工具步骤执行、模型错误可控退出）、**循环内上下文刷新**（间隔触发、关闭时不触发）、**自动事实抽取**（会话结束后提取事实写入记忆）。
- `jam-llm`：用量归一（缓存读取与新输入拆分，兼容 OpenAI 与 DeepSeek 两种报文字段）。
- `jam-memory`：事实写入/取代/重新激活、TTL 过期、搜索、常驻块渲染、规则分类器。
- `jam-memory-sqlite`：SQLite 持久化存储、scope 隔离、重启重建索引、三路融合评分。
- `jam-knowledge`：纯文本/PDF/DOCX/XLSX 解析、按路径导入、文档切块、重复导入幂等替换、重启后索引重建、混合检索命中、检索工具引用编号与提示。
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
├── jam-logic/                  # 逻辑组件与子组件（含 LLM 增强：LlmIntentClassifier/LlmAnswerScorer/FactConsistencyVerifier/AdaptiveLoopController/FactExtractor）
├── jam-components/
│   ├── jam-llm/                # Mock / OpenAI 兼容模型
│   ├── jam-memory/             # 记忆接口与上下文（纯接口，零外部依赖）
│   ├── jam-memory-sqlite/      # SQLite 持久化存储实现（可选）
│   ├── jam-tool/               # 工具、Skill（YAML + SKILL.md）、MCP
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
- 分层记忆的语义事实抽取默认依赖 Agent 主动写入（通过 `memory_write` 工具）；启用 `auto-fact-extraction: true` 后框架自动用 LLM 从对话中提取事实。LLM 增强组件（`LlmIntentClassifier`、`LlmAnswerScorer`、`FactConsistencyVerifier`、`LlmFactExtractor`）在无 ChatModel 或调用失败时自动降级到规则实现。
- UI 面向单机管理场景，未内置鉴权与多租户。
- 工具参数校验覆盖常用 JSON Schema 子集，不支持完整 2020-12 关键字；`idempotencyKey` 去重缓存在进程内存中，重启后不保留。
- 会话工具权限上限默认 `read`，需要写入或不可逆操作时须显式配置 `tool-permission`，或在单个 `AgentRequest` 中提升。
- MCP 工具按服务端 `annotations` 推断档位；远程入参 Schema 的可选字段需要声明默认值，否则会因严格契约注册失败。jam 只实现 MCP 客户端（宿主侧），不提供 MCP 服务端。
- 当前为 `0.1.0-SNAPSHOT`，API 可能调整。

## 贡献

欢迎提交 Issue 与 Pull Request：

1. Fork 仓库并创建特性分支：`git checkout -b feature/my-feature`。
2. 保持现有代码风格，新增扩展点请补充 SPI 声明与单元测试。
3. 提交前运行 `mvn test` 确保全部通过。
4. PR 描述中说明变更动机、实现方式与测试结果。

## 许可证

当前仓库尚未包含 `LICENSE` 文件。如需开源发布，建议补充 Apache-2.0 或 MIT 许可证，并在本节同步更新。
