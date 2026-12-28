# 模块生命周期 / Module lifecycle

模块体系从 0.2.0 开始，按“是否注册或控制游戏内容”分为行为模块、内容模块和常驻核心内容。当前状态更新到 0.3.2。

## 行为模块

例如：

- `typewriter_keyguard`
- `speed_display`
- `cable_blueprint`

它们不注册新物品/方块，可以在运行时读取配置并立即生效。
配置开关关闭后，模块的交互/显示逻辑停止，但已存在的方块实体数据仍然保留，重新开启后可以继续使用。

## 内容模块

内容模块负责注册或控制新方块、物品、配方、创造模式入口等内容。

Minecraft 的注册表在游戏启动后不能安全地注销物品/方块，所以内容模块必须遵循：

1. **注册始终发生**：无论开关是否打开，注册代码都执行，避免进入世界时注册表缺失。
2. **开关只控制可见性和行为**：关闭时隐藏创造模式入口、禁用配方/掉落/交互，而不是移除注册项。
3. **按需要冻结状态**：`OddityModule.requiresWorldReload()` 返回 `true` 的模块，其启用状态在进入世界时取一次快照；配置菜单中的修改不会立即改变当前世界。
4. **退出世界并重新进入后生效**：需要冻结的模块在重新进入时重新读取快照。已经在世界中的物品不会凭空删除；关闭内容模块后，旧物品仍然存在，但不再能正常使用或获得。
5. **无需世界冻结的模块**：如果开关只影响“是否允许新转换/新获得”，而不改变已有内容的行为，可以不覆盖 `requiresWorldReload()`，配置即时生效。

### 现有内容模块

`fence_encased_shaft`（0.2.2）：

- 注册 `fence_encased_shaft` 与 `bar_encased_shaft` 技术方块。
- 方块始终注册，不会在运行中注销。
- 配置 `modules.fence_encased_shaft.enabled` 只控制能否新建包壳传动杆；已有的包壳方块继续正常工作。
- 没有物品和创造模式入口。
- 因此不要求世界重载，`requiresWorldReload()` 使用默认的 `false`。

## 常驻核心内容

常驻内容不是可开关模块；它没有 `OddityModule` 实例、模块 ID 或启用配置，始终注册和生效。

`long_train_track`（0.3.0）是第一个常驻核心内容：

- 注册长列车轨道方块、物品、配方、模型与掉落表。
- 没有 `modules.long_train_track.enabled` 之类的开关。
- 因此不涉及“进世界冻结启用状态”；它只需要遵守“注册项始终存在”的约束。
- 0.3.1 的铺轨预览颜色、HUD、临时区块票据和弯道渲染都是围绕该内容的客户端/临时行为调整，没有新增常驻注册项。

## 配置

0.3.2 起所有配置项只分布在 CLIENT（渲染/界面）与 SERVER（玩法规则、限制、服务端行为，含 CCA 线缆蓝图）两个文件中，与 Create 本体的划分一致；COMMON 只在确有真正跨端共享的数据（如世界生成）时才应使用，本模组当前没有 COMMON 配置项。

- 行为模块可以在运行时立即关闭。
- 内容模块的配置项需要说明修改何时生效。
- 如果关闭模块会影响已有方块/物品的行为，配置项应标注“进入世界后生效”，并实现 `requiresWorldReload()`。
- 关闭内容模块后，已存在的物品/方块不应导致崩溃；相关逻辑必须 fail-open（检测不到注册内容时直接跳过）。

## 当前状态（0.3.2）

| 类别 | 内容 |
| --- | --- |
| 行为模块 | `typewriter_keyguard`、`speed_display`、`cable_blueprint` |
| 内容模块 | `fence_encased_shaft`（0.2.2，配置即时生效，仅控制新转换） |
| 常驻核心内容 | `long_train_track`（0.3.0，无模块开关） |
| 系统模块 | `distant_horizons_far_train_rendering`（0.3.2，CLIENT 客户端配置的**单客户端开关**控制本客户端的远景轨道、远距车厢/转向架/机械结构、连接索与烟雾渲染，并向服务端订阅列车快照；服务端无独立开关、只向已订阅客户端发送快照；需要客户端安装 DH；禁用时停止渲染并恢复原版/DH 原生渲染） |
| 编辑体验模块 | `train_track_editing_experience`（0.3.2，按 Create 惯例按职责拆分）：CLIENT 配置含 `placement_preview`、`aligned_track_count_hud`；SERVER 配置含 `keep_start_chunk_loaded`、`wrench_batch_removal`（另有整数上限 `max_removed_blocks`，0–128，默认 64）；禁用时清理临时票据、选择与预览等状态 |

0.3.1 的铺轨预览颜色/HUD、起点区块临时票据与弯道客户端轨道图渲染，在 0.3.2 中归入 `train_track_editing_experience` 与 `distant_horizons_far_train_rendering` 两个可配置模块。

0.2.0 时还没有内容模块；当时这条约束只记录在接口和文档中。0.2.2 的 `fence_encased_shaft` 是第一个可开关的内容模块，0.3.0 的 `long_train_track` 则是第一个常驻核心内容。
