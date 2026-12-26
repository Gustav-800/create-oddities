# 0.3.2 Distant Horizons 轨道 LOD 方案

状态：原型已实现，作为 0.3.2 的先行内容；伺服传动箱在 DH 轨道 LOD 完成后继续，两者同一版本发布，不单独发版。

## 问题

Distant Horizons（DH）的远景 LOD 是面向普通方块体的体素 LOD，并且主要使用方块颜色/材料进行简化。Create 的轨道有两个额外问题：

- 精细的钢轨、枕木模型在 LOD 中会被大幅降采样，远景表现很粗糙。
- 普通弯道并不是逐方块实心结构，而是存储在端点方块实体中的 `BezierConnection`；区块卸载后，DH 没有对应的方块几何，因此**非对齐弯道根本无法出现在 LOD 中**。

## 调研结论

本机使用的 Distant Horizons 为 `3.3.3-1.21.1-fabric-neoforge`。其 API 提供了自定义 LOD 渲染对象：

- `DhApi.Delayed.customRenderObjectFactory`
  - `createForSingleBox(...)`
  - `createRelativePositionedGroup(...)`
  - `createAbsolutePositionedGroup(...)`
- `IDhApiLevelWrapper.getRenderRegister()` 返回 `IDhApiCustomRenderRegister`
- `IDhApiCustomRenderRegister.add/remove(IDhApiRenderableBoxGroup)`
- `IDhApiRenderableBoxGroup` 本质上是一个可添加 `DhApiRenderableBox` 的列表
- `DhApiRenderableBox` 支持世界坐标 min/max、颜色、材质（`EDhApiBlockMaterial`，例如 `METAL`、`WOOD`）以及组级光照/SSAO

局限：

- 自定义盒子是**轴对齐长方体**，不能直接使用旋转多边形或任意网格。
- 颜色/材质是简化表现，不能还原完整的枕木细节。
- 自定义组由 DH 的 generic 渲染器绘制，需要处理与正常区块渲染的重叠与剔除。
- 自定义渲染属于 DH 的可选 API；DH 未安装或版本不匹配时必须自动跳过。

## 推荐方案

使用 **DH 自定义 LOD 盒子组**，由客户端轨道图生成远处的简化轨道几何。

### 数据来源

- 使用已经同步的 `CreateClient.RAILWAYS` 客户端轨道图，不额外向服务端请求数据。
- 对每条边：
  - `turn == null`：生成简化的直轨带。
  - `turn != null`：沿 `BezierConnection` 采样，生成分段盒子。
- 轨道图版本变化时重建缓存，而不是每帧扫描。

### 几何简化

- 对齐直轨：沿轨道轴生成窄的轨面带，长轨的 2:1 边按真实斜率分段，不再使用 DH 的粗方块 LOD。
- 非对齐弯道：按曲线长度和距离选择采样间距（例如近处 1 格、远处 2–4 格），每段用轴对齐盒子近似轨道带/枕木。
- 颜色和材质取自 `TrackMaterial`：钢轨使用金属材质，枕木使用木/石色系。
- 只生成远景所需的简化几何；近处由正常区块渲染负责。

### 活跃范围与去重

- 以区域/区块为单位组织 `IDhApiRenderableBoxGroup`，根据玩家距离切换 `setActive`。
- 在正常加载区块范围内不激活对应的 LOD 组，避免与真实轨道模型重叠或闪烁。
- 只对 DH 存在且处于 LOD 渲染时启用；FH/正常视距区域不重复绘制。
- 没有 DH 时不注册任何自定义组，现有渲染路径不受影响。

### 兼容与生命周期

- 作为独立的 **Distant Horizons 可选兼容模块** 实现；DH 只是 `compileOnly`/可选依赖。
- 所有 DH 类型集中在一个兼容层中，DH 缺失时不会触发类加载。
- 轨道曲线/直轨数据删除或轨道图版本变化时移除并重建组。
- 世界卸载、维度切换、DH 重载时释放组。
- 不放置代理方块，不影响轨道图、列车、碰撞、掉落或存档。

## 分阶段实施

### 阶段 0：API 原型

- 验证自定义盒子组在世界中的坐标、光照、材质和深度关系。
- 确认 DH 自定义对象与正常区块渲染的遮挡/禁用策略。
- 记录 DH API 版本要求。

### 阶段 1：直轨 LOD

- 从客户端轨道图生成直轨简化带。
- 重点验证 2:1 长轨的斜率和位置。
- 验证近处不重复、远处可见。

### 阶段 2：弯道 LOD

- 对 `BezierConnection` 做自适应采样。
- 验证弯道在端点区块卸载后仍然出现在远景 LOD。
- 调整盒子的宽度、高度与采样密度，避免远景出现明显锯齿或断线。

### 阶段 3：收尾

- 可选配置（仅在需要时提供；默认启用 DH 兼容）。
- DH 缺失/版本不匹配/轨道图不可用时的 fail-open 测试。
- 性能对比：大量轨道、多个长弯道、DH LOD 距离较大的场景。

## 验收标准

- DH 未安装或关闭时无启动错误、无行为变化。
- 对齐长轨在远景中按 2:1 方向连续显示，不再显示为正常方块体 LOD。
- 弯道在端点区块卸载后仍能按近似曲线显示。
- 正常区块范围内不出现重复轨道或严重 Z-fighting。
- 不产生代理方块、不额外加载区块、不改动服务端数据。

## 当前原型

- 客户端类：`DistantHorizonsTrackLod`
- 配置：`modules.distant_horizons_track_lod.enabled`（默认启用）
- 可选依赖：仅 `DistantHorizonsApi 7.2.0` 编译时依赖；DH 本体不打包
- 数据源：客户端 `CreateClient.RAILWAYS` 轨道图（直轨与 `BezierConnection` 弯道）
- 分组：按 16×16 区块列生成 `IDhApiRenderableBoxGroup`
- 轨距：按 `BezierConnection` 的钢轨偏移 `0.965` 格，实际轨距 `1.93` 格
- 简化几何：双钢轨约 0.25 格采样，锈褐钢轨、银色轨顶亮条、石质枕木；枕木间距 0.5 格、宽度 0.25 格
- 颜色：从 Create `standard_track.png` 提取锈褐钢轨与石质枕木色阶
- 活跃范围：从正常视距边界前 64 格开始 smoothstep 渐入，96 级透明度交叉淡化
- 距离判定包含 Y 轴（按 LOD 组的 Y 范围计算），玩家位于轨道正上方高空时仍能正常激活 LOD
- 长弯道（>=512 格）每 5 秒输出一条弯道裁剪诊断日志，包含总段数与可见段数
- 原生去重：DH 存在且本模块启用时，将全部 `TrackBlock`（包括长轨）加入 DH 渲染期忽略方块列表，并清除 DH 渲染缓存，避免原生方块 LOD 与自定义轨道重叠；配置关闭时恢复
- 不放置代理方块、不额外加载区块；DH 未安装或 API 不兼容时自动跳过

### 待验证

- DH 实际渲染位置、颜色和 Y 高度
- 与已加载区块的边界衔接及去重
- 大量轨道时的盒子和组数量性能
- 弯道与 2:1 长轨的视觉连续性
- 渲染期忽略方块后，旧 DH LOD 缓存是否正常刷新
