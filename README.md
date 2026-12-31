# Create Oddities / 机械动力：奇思妙想

**A modular companion for Create: small fixes, careful tweaks, and the occasional new machine.**

**机械动力及其附属的模块化补丁与扩展：修复小问题，调整旧机制，偶尔加点新东西。**

> 这个项目始于无线红石打字机的按键冲突修复。从 0.1.0 起，它以 **Create Oddities / 机械动力：奇思妙想** 的名字继续扩展。

[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1-62b47a.svg)](https://www.minecraft.net/)
[![NeoForge](https://img.shields.io/badge/NeoForge-21.1.228%2B-f16436.svg)](https://neoforged.net/)
[![Create](https://img.shields.io/badge/Create-6.0.10%2B-c89b5a.svg)](https://modrinth.com/mod/create)
[![CurseForge](https://img.shields.io/badge/CurseForge-Create%20Oddities-f16436)](https://www.curseforge.com/minecraft/mc-mods/create-oddities)
[![Build](https://github.com/Gustav-800/create-oddities/actions/workflows/build.yml/badge.svg)](https://github.com/Gustav-800/create-oddities/actions/workflows/build.yml)

**下载 / Download:** [GitHub Releases](https://github.com/Gustav-800/create-oddities/releases) · [CurseForge](https://www.curseforge.com/minecraft/mc-mods/create-oddities)

## 项目定位 / What this is

Create Oddities 是面向 **Create 本体及其附属** 的模块化补丁集合，而不是某一个附属的专属修复模组。

它的目标包括三类内容：

- **修复**：处理 Create 或附属在特定组合下出现的漏洞、数据丢失和兼容问题；
- **调整**：在不破坏原有玩法的前提下，让某些机制更平滑、更合理；
- **拓展**：在 Create 的体系内增加少量新组件或新行为。

功能与内容按模块组织；可选的修复/调整模块通常可以单独启用/禁用并调整参数，不安装对应附属时相关模块自动关闭，游戏仍可正常启动。长列车轨道是独立内容，常驻注册且无配置项。

## 当前状态 / Status

| 版本 | 状态 | 内容 |
| --- | --- | --- |
| **0.3.2** | Beta（GitHub Release；CurseForge Beta，文件 ID 10762304） | **DH远距离列车渲染优化**（客户端统一开关：远景轨道、远距车厢/转向架/机械结构、连接索、烟雾及服务端快照订阅）；**列车轨道编辑体验优化**（放置预览线、对齐轨道数量 HUD、起点区块保持加载、扳手批量拆除及各功能独立开关）；性能优化 |
| **0.3.1** | Beta（GitHub Release；CurseForge Beta，文件 ID 10762300） | 辅助铺轨预览：绿色/粉色渐变、对齐轨道数量 HUD；起点周围 3×3 区块临时加载；所有弯道统一由客户端轨道图渲染；Xaero/Create 列车地图按真实斜率绘制长轨直线 |
| **0.3.0** | Beta（GitHub Release；CurseForge Beta，文件 ID 10448312） | 八方向 2:1 长列车轨道、批量放置、弯道/列车/站点兼容、掉落与工具标签 |
| **0.2.2** | Beta（GitHub Release；CurseForge Beta） | 传动杆包壳栅栏/栏杆、图标/封面、构建与测试基础设施 |
| **0.2.1** | 已发布（GitHub Release；CurseForge Beta） | C1 CCA 线缆蓝图、确定性构建、COMMON 配置收尾 |
| **0.2.0** | 已发布（GitHub Release；CurseForge Beta） | 模块加载器、双端配置、打字机迁移、速度传感器单位选择；CBCAT 使用其自带开关 |
| **0.1.2** | 已发布（GitHub + CurseForge） | 68 个可绑定键之外全部放行；F3 组合键可用；Esc 退出；F11 全屏；仅 Create 前置，Simulated 可选 |
| **0.1.1** | 已发布 | 修复 F11 键码；Esc/F3/F11 放行；内部 id `create_oddities`、仅 Create 前置、Simulated 可选 |
| **0.1.0** | 早期开发版 | 首个 Create Oddities 构建：更名、内部 id 迁移、依赖调整 |
| **1.0.0** | 已发布（旧名 *Create: Every Key a Gem* / *机械动力：字字珠玑*） | 打字机按键保护。客户端模组，需要 Simulated |

> **关于版本表顺序**：表中版本按实际发布时间从新到旧排列。**1.0.0 是本模组前身（旧名 Create: Every Key a Gem / 机械动力：字字珠玑）的更早发布**，发布时间早于 0.1.0，因此列在表格最后；它并不是 0.3.2 之后的新版本。
>
> **重要**：1.0.0 的 jar 仍然是旧名字、旧依赖（需要 Simulated）。它不是完整的 Create Oddities。0.1.1 与 0.1.2 均已发布；0.2.0、0.2.1 和 0.2.2 已在 GitHub 发布，并已上传 CurseForge。0.3.0 已发布 GitHub Release，并已上传 CurseForge Beta（文件 ID `10448312`）；0.3.1 已发布 GitHub Release，并已上传 CurseForge Beta（文件 ID `10762300`）；0.3.2 已发布 GitHub Release，并已上传 CurseForge Beta（文件 ID `10762304`）。
>
> 0.1.x 起内部 mod id 改为 `create_oddities`。它和 1.0.0 的 `every_key_a_gem` 会被加载器视为两个不同模组；升级时必须先移除旧 jar，不能同时安装。

## 设计原则 / Design rules

1. **唯一硬前置是 Create 本体。**  
   Create: Aeronautics / Simulated、Create: Crafts & Additions、Create Big Cannons、CBCAT、CBCMW 等全部是**可选联动**。

2. **缺附属不崩游戏。**  
   对应附属不存在时，相关模块自动禁用；其余模块照常工作。

3. **一切可配置。**  
   模块通过 NeoForge 配置提供启用/禁用开关和参数，默认值安全；可在 Create 的配置界面中直接调整。

4. **客户端/服务端边界清晰。**  
   0.2.0 起模组本体为双端。打字机按键保护是纯客户端模块；速度传感器单位数据在服务端，需要双端安装。涉及方块、配方和动力网络的模块会明确标注安装侧。

5. **不复制附属代码。**  
   优先使用公开 API、反射和软依赖；不打包、不重编译其他模组的代码或素材。

## 模块 / Modules

| 模块 | 状态 | 前置 | 说明 |
| --- | --- | --- | --- |
| **Typewriter Keyguard** | ✅ 1.0.0（旧名）/ 0.2.0 当前 / 客户端 | Create + 可选 Simulated | 打字机激活时接管键盘；68 个可绑定键之外放行，F3 组合键可用，Esc 退出，F11 全屏；`modules.typewriter_keyguard` |
| **Cable Blueprint Fix** | 🟢 0.2.1 | Create + 可选 Create: Crafts & Additions | 让 CCA 电线在 Create 蓝图打印后保留，并支持旋转/镜像；开关为服务端配置 `modules.cable_blueprint`（同步给客户端用于预览） |
| **Fence Encased Shaft** | ✅ 0.2.2 | Create | 手持传动杆右键原版栅栏/栏杆或 Create 金属栏杆，生成可传动的包壳方块；无物品，扳手只拆回传动杆，栅栏保留 |
| **Speed Display** | 🟢 0.2.0 / 双端 | Create + 可选 Aeronautics | 每个速度传感器可在侧面切换 m/s、km/h、节；最大速度设置上限分别为 50 / 180 / 100；显示链接和护目镜同步 |
| **Long Train Track** | 🟢 0.3.0 / 双端 | Create + 可选 Aeronautics（列车联动） | 2:1 长列车轨道：√5 长度、4 根枕木、八方向、直线批量放置、与普通轨道弯道连接；支持列车和站点，站点不能拆装列车；无配置项 |
| **DH远距离列车渲染优化** | 🟢 0.3.2 / 客户端 | Create + 可选 Distant Horizons | 用真实轨道模型/曲线渲染远景轨道，并渲染远距车厢、转向架、机械结构、连接索与远景烟雾；客户端单开关控制渲染与快照订阅，关闭后不渲染，服务端只向订阅客户端发送快照；三档渲染预设控制远景 LOD（BOX/DOT 降级与远距轨道线条） |
| **列车轨道编辑体验优化** | 🟢 0.3.2 / 客户端 + 服务端 | Create | 轨道放置预览线优化、对齐轨道数量 HUD（CLIENT）；起点 3×3 区块保持加载、扳手批量拆除（含等效轨道上限、再次右键取消选中）（SERVER）；各功能独立开关 |

### Long Train Track 说明

- 方块长度 `√5`，2:1 斜率，实际角度约 `26.565°`，配四根枕木。
- 支持八方向、直线批量放置、弯道连接、列车行驶、站点和扳手重定位。
- 与普通斜轨一样，站点不能拆解或组装列车。
- 长轨模型是对 Create 轨道几何的大幅修改版本；纹理只在运行时引用 Create 的资源，不复制纹理文件。
- 曲线批量放置的长轨消耗按长轨轴长折算；普通轨道弯道消耗不变。

## 兼容性 / Compatibility

| 项目 | 要求 |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.228 或更高 |
| Create | 6.0.10 或更高 |
| 必需前置 | **仅 Create**（0.1.x 起） |
| 可选联动 | Create: Aeronautics / Simulated、Create: Crafts & Additions、Create Big Cannons、CBCAT、CBCMW |

**1.0.0 例外**：当前已发布的打字机模块需要 Create: Aeronautics（内含 Simulated 1.3.2+）。0.1.x 已把 Simulated 改为可选。

## 本地构建 / Building

从 0.2.2 起 Gradle 是正式构建方式；`build.ps1` 保留为本机离线备用。版本只在 `gradle.properties` 的 `mod_version` 中维护。详细说明见 [docs/BUILDING.md](docs/BUILDING.md)。

## 模块生命周期 / Module lifecycle

注册项不能在运行中安全注销。需要冻结启用状态的内容模块通过 `OddityModule.requiresWorldReload()` 声明，并在重新进入世界后生效；只控制新转换/新获得的内容模块可以即时生效。长列车轨道属于常驻核心内容，没有模块开关。详细约定见 [docs/MODULE-LIFECYCLE.md](docs/MODULE-LIFECYCLE.md)。

## 配置 / Configuration

当前使用两个 NeoForge 配置（遵循 Create 本体的划分：渲染/界面在 CLIENT，玩法规则与限制在 SERVER；本模组没有 COMMON 配置项）：

- `config/create_oddities-client.toml`：客户端渲染/界面开关（打字机按键保护、DH远距离列车渲染优化、列车轨道编辑体验优化的预览线与 HUD）
- `config/create_oddities-server.toml`：服务端规则与限制（速度传感器、包壳传动杆、CCA 线缆蓝图、列车轨道编辑体验优化的起点区块加载与扳手批量拆除）；SERVER 配置会同步给客户端

只有一个开关的模块在配置文件中是所属分组下的布尔值，在 Create 配置界面里会直接在右侧显示开关；带附加选项的模块（速度单位显示的默认单位、扳手批量拆除的数量上限）仍保留子界面。

| 配置项 | 默认 | 说明 |
| --- | --- | --- |
| `modules.typewriter_keyguard` | `true` | 打字机按键保护 |
| `modules.distant_horizons_far_train_rendering` | `true` | **DH远距离列车渲染优化**客户端渲染开关（CLIENT）：控制本客户端是否渲染远景轨道、远距车厢/转向架/机械结构、连接索与烟雾，并向服务端声明是否需要列车快照；服务端只向开启的客户端发送快照 |
| `modules.distant_horizons_far_rendering_preset` | `BALANCED` | **DH远距离列车渲染优化**·客户端：远景渲染质量预设；可选 `PERFORMANCE`（更早简化，开销最低）、`BALANCED`（平衡，默认）、`QUALITY`（最远保留真实模型与完整效果）；修改立即生效 |
| `modules.speed_display.enabled` | `true` | 服务端启用速度传感器单位选择 |
| `modules.speed_display.default_unit` | `METERS_PER_SECOND` | 新放置传感器的默认单位；可选 `KILOMETERS_PER_HOUR`、`KNOTS` |
| `modules.fence_encased_shaft` | `true` | 允许传动杆与栅栏/栏杆包壳 |
| `modules.cable_blueprint` | `true` | **服务端**：蓝图打印保留 CCA 电线节点（配置同步给客户端用于预览） |
| `modules.train_track_editing_experience.placement_preview` | `true` | **列车轨道编辑体验优化**·客户端：轨道放置预览线优化 |
| `modules.train_track_editing_experience.aligned_track_count_hud` | `true` | **列车轨道编辑体验优化**·客户端：对齐轨道数量 HUD |
| `modules.train_track_editing_experience.keep_start_chunk_loaded` | `true` | **列车轨道编辑体验优化**·服务端：保持起点区块加载 |
| `modules.train_track_editing_experience.wrench_batch_removal.enabled` | `true` | **列车轨道编辑体验优化**·服务端：扳手批量拆除 |
| `modules.train_track_editing_experience.wrench_batch_removal.max_removed_blocks` | `64` | **列车轨道编辑体验优化**·服务端：单次批量拆除的等效轨道数量上限（轨道方块各计 1，贝塞尔弯道按长度折算，至少 1；`0`–`128`，整数；`0` 表示不允许拆除） |

每个传感器的单位保存在方块实体 NBT 中，由侧面选择行为同步；全局配置只提供默认值。配置在游戏启动时加载，模块缺失对应附属时自动禁用。

“DH远距离列车渲染优化”的渲染开关是 CLIENT 客户端配置：服务端只向开启该开关（且已订阅）的客户端发送列车快照，关闭的客户端不接收也不渲染，并会通知服务端停止向其发送；客户端收不到新快照约 2 秒后自动清除并恢复原版显示。远景轨道由客户端自身的 Create 轨道图绘制、不依赖快照。按 Create 惯例，“列车轨道编辑体验优化”的客户端项（预览线、HUD）在 CLIENT 配置，服务端项（起点区块加载、扳手批量拆除及上限）在 SERVER 配置。

“DH远距离列车渲染优化”的渲染预设控制远景 LOD：远景列车按屏幕投影尺寸与距离分为 FULL / BOX / DOT 三级（带滞回）；非 FULL 车厢不再绘制完整模型、转向架动画、机械结构、连接索与烟雾，改用有色盒或面向相机的小点。超过预设轨道线条距离后，真实轨道模型（原版轨道、2:1 长轨与贝塞尔弯道）改用按区域缓存的彩色线条（长轨黄铜色、其余钢色），仍走 DH 渲染通道与深度。预设修改立即生效，关闭渲染开关后整套远景系统仍随之停用。

## 安装 / Installation

### 1.0.0（旧版发布，legacy）

1. Minecraft 1.21.1 + NeoForge 21.1.228+
2. Create + Create: Aeronautics（及其前置 Sable）
3. 把 `create-every-key-a-gem-1.0.0.jar` 放进 `mods/`
4. 完全重启游戏

### 0.3.2（Beta）

1. 先移除旧版 `create-oddities-0.1.x.jar` / `0.2.x.jar` / `0.3.0.jar` / `0.3.1.jar`
2. 需要 Create 6.0.10+；Create: Aeronautics / Simulated、Create: Crafts & Additions、Distant Horizons 均为可选
3. 把 `create-oddities-0.3.2.jar` 放进 `mods/`
4. 完全重启游戏

### 0.3.1（Beta）

1. 先移除旧版 `create-oddities-0.1.x.jar` / `0.2.x.jar` / `0.3.0.jar`
2. 需要 Create 6.0.10+；Aeronautics、CCA 可选
3. 把 `create-oddities-0.3.1.jar` 放进 `mods/`
4. 完全重启游戏

### 0.3.0（Beta）

1. 先移除旧版 `create-oddities-0.1.x.jar` / `0.2.x.jar`
2. 需要 Create 6.0.10+；Aeronautics、CCA 可选
3. 把 `create-oddities-0.3.0.jar` 放进 `mods/`
4. 完全重启游戏

### 0.2.2（Release）

1. 先移除旧版 `create-oddities-0.1.x.jar` / `0.2.0` / `0.2.1`
2. 需要 Create；Aeronautics、CCA 可选
3. 把 `create-oddities-0.2.2.jar` 放进 `mods/`
4. 完全重启游戏

### 0.2.1（Release）

1. 先移除旧版 `create-oddities-0.1.x.jar` / `0.2.0`
2. 需要 Create；Aeronautics、CCA 可选
3. 把 `create-oddities-0.2.1.jar` 放进 `mods/`
4. 完全重启游戏

### 0.2.0（Release）

1. 先移除 1.0.0 的 `create-every-key-a-gem-1.0.0.jar`（内部 id 不同，不能共存）；再替换旧的 `create-oddities-0.1.x.jar`
2. 只需要 Create；Aeronautics / Simulated、Create: Crafts & Additions 可选
3. 把 `create-oddities-0.2.0.jar` 放进 `mods/`
4. 完全重启游戏

服务端安装：速度传感器单位模块需要服务端也安装本模组；打字机按键保护只在客户端生效。

## 构建 / Building

### Gradle（正式构建）

```bash
./gradlew build
# Windows
.\gradlew.bat build
```

构建会运行单元测试，并生成 `build/libs/create-oddities-<version>.jar`。

### PowerShell（离线备用）

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1 `
  -MinecraftDir 'C:\path\to\.minecraft' `
  -ModsDir 'C:\path\to\.minecraft\mods'
```

Gradle 需要访问 Create Maven、NeoForge Maven 和 Modrinth；网络不通时使用 PowerShell 脚本和本机已安装的 jar。

## 链接 / Links

- GitHub：<https://github.com/Gustav-800/create-oddities>
- GitHub Releases：<https://github.com/Gustav-800/create-oddities/releases>
- GitHub Release v0.3.2：<https://github.com/Gustav-800/create-oddities/releases/tag/v0.3.2>
- GitHub Release v0.1.2：<https://github.com/Gustav-800/create-oddities/releases/tag/v0.1.2>
- CurseForge：<https://www.curseforge.com/minecraft/mc-mods/create-oddities>
- MC百科：[机械动力：奇思妙想](https://www.mcmod.cn/class/32518.html)（更名/0.1.2 审核中）
- Cable Guard 早期实验：<https://github.com/Gustav-800/create-cable-guard>
- Mechanical Principles 早期实验：<https://github.com/Gustav-800/create-mechanical-principles>

## 许可 / License

MIT。详见 [LICENSE](LICENSE)。本项目只调用公开 API，不复制受限模组的代码或素材。

本项目为非官方附属，与 Create、Create: Aeronautics、Simulated、Create: Crafts & Additions、Create Big Cannons 等项目的开发团队无隶属关系。
