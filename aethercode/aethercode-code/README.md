# aethercode-code — `deepagents-code` 的 Java 移植（**在建的，不在产品 classpath 上**）

> **这个模块不是 AetherCode 产品的一部分。** 它是 Python 产品 `deepagents-code`
> 的 Java 21 移植，工作进行中。**没有任何模块依赖它** —— 它不在产品的 classpath 上，
> 也不进守护进程 jar。

## 为什么它还留在仓里

移植还没做完，而且**痕迹很明显**：`code/hooks/` 里同一代类型存在**两版**
（`hooks/HookContext` 与 `hooks/models/HookContext` 并存），`tui/` 有 70 个文件，
`client/` / `plugins/` / `skills/` / `mcp_providers/` 各有一整套自己的面。
这是「移植到一半」的形状，不是「一个能用的产品面」的形状。

删掉它等于丢掉移植进度，所以它留在仓里 —— **但它不该被当成产品能力**。

## ★ 它不是本仓库的 hook 系统 ★

本仓库的 hook 系统**只有一套**：`aethercode-hooks` 里的
`org.aethercode.hooks.Hook` + `HookRegistry`（装配在 `AetherCodeEngine` 构造器 →
`Hooks.asPreBridge` / `asPostBridge` → `StreamingToolExecutor`），
详见 `doc/tech-docs/hook-system.md`。

`code/hooks/` 里那套（`HookEngine` / `Manager` / `Runner` / `Loading` / `Migration` /
`TranscriptStore` / `Legacy` 等）是**移植稿**：

- **零生产调用方** —— 全仓没有任何模块依赖 `aethercode-code`；
- **没有一行测试** —— 本模块 274 个源文件、0 个测试文件；
- 真正「两套 hook 机制并存」的那一套（遗留的 `core.tool.ToolHook` + 注册表 + 超时器）
  已在 **R419v 删除**，并由门禁 `HookMechanismUniquenessR419vTest` 钉住
  （core 主源码里不得再出现它）。

⇒ 读仓里与「hook」有关的代码时，**只有一处要看：`aethercode-hooks`**。
