# 0.3.2 Distant Horizons 轨道 LOD 方案

状态：DH 盒子原型已被自定义远景渲染层替代；直轨远景使用 Create 原版 `tie`/`leftSegment`/`rightSegment` 模型，弯道继续使用客户端轨道图分段渲染。两者同属 0.3.2，不单独发版。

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

- 客户端类：`TrackGraphCurveRenderer`（弯道）、`TrackGraphStraightRenderer`（直轨）、`DistantHorizonsTrackLod`（仅负责 DH 原生轨道排除）
- 配置：`modules.distant_horizons_far_train_rendering.enabled`（CLIENT 客户端配置，默认启用，属于统一的“DH远距离列车渲染优化”系统；客户端用该开关控制远景轨道/列车/连接索/烟雾渲染并订阅服务端快照）
- 可选依赖：仅 `DistantHorizonsApi 7.2.0` 编译时依赖；DH 本体不打包
- 数据源：客户端 `CreateClient.RAILWAYS` 轨道图（直轨与 `BezierConnection` 弯道）
- 弯道：沿贝塞尔曲线分段渲染，段距离以 DH LOD 范围为界；使用 Create 的 `tie`/`leftSegment`/`rightSegment` 原版模型与纹理
- 渲染阶段：自定义弯道和直轨都在 AFTER_LEVEL 绘制，确保晚于 DH 在 translucent/tripwire 区块层中的渐变合成
- 静态轨道：未加载区块中的直轨、45° 斜轨、2:1 长轨和坡道使用对应的真实 `BlockState` 模型渲染，不再生成 DH 盒子
- 图边展开：Create 会把一段连续直轨合并成一条跨多个方块的图边；远景渲染按方块轴向步长展开全部实际方块位置并逐块判断区块归属，避免一条边只渲染一个模型造成的间隔缺失
- 裁剪距离：严格采用 DH 的 `chunkRenderDistance * 16`，不再受原版视距截断
- 启用条件：仅当 DH 已安装、本模块配置启用、DH LOD 渲染启用且渲染距离有效时启用；否则恢复 Create 原生主端点曲线渲染
- 区块边界：按轨道方块中心所在区块判断，避免长轨在区块边界被整段截断
- 原生去重：DH 的 `ignoredRenderBlockCsv` 使用方块 ID；启用时写入所有继承 `TrackBlock` 的方块 ID 并清除 DH 缓存，配置关闭时移除
- 旧版 92,068 盒子的 DH 盒子 LOD 原型代码已移除；现由自定义远距轨道渲染器接管
- 不放置代理方块、不额外加载区块；DH 未安装或 API 不兼容时自动跳过

### 待验证

- DH 实际渲染位置、颜色和 Y 高度
- 与已加载区块的边界衔接及去重
- 大量轨道时的盒子和组数量性能
- 弯道与 2:1 长轨的视觉连续性
- 渲染期忽略方块后，旧 DH LOD 缓存是否正常刷新

## 降低盒子数量方案评估

实测日志中，一段 1029 格长弯道让 DH LOD 达到约 92,068 个盒子、182 个组。按当前几何估算，其中约 4.5 万个盒子来自这段弯道，枕木横梁占最大比例。

| 方案 | 做法 | 预计效果 | 风险 |
| --- | --- | --- | --- |
| 保持 DH 盒子 API，只做自适应简化 | 拉大采样步长、合并直轨、减少枕木小盒子 | 可降低约 30%–60% | 无法实现真正旋转的枕木；外观取舍较明显 |
| 修改 DH 底层通用对象渲染 | 给 `RenderableBoxGroup`/VBO 增加旋转属性，修改 direct 和 instanced 着色器 | 每根枕木 1 个旋转盒子，钢轨分段旋转，盒子数可降到约 5k–10k | 依赖 DH 内部实现；需同时兼容 direct/instanced/不同渲染后端；DH 更新容易失效 |
| 自定义远景轨道渲染层 | 绕过 DH 盒子，在客户端渲染阶段用自建顶点缓冲绘制带旋转的钢轨/枕木，可带 UV | 几何最灵活、盒数最低，也能引用 Create 纹理 | 需要处理 DH 的深度/雾/渐入和世界渲染顺序；工作量中等偏高 |
| 覆盖 DH 通用对象着色器 | 用 `IDhApiGenericObjectShaderProgram` 注入自定义着色器 | 可以控制表现 | 盒子数据本身仍无旋转字段，仍需改 VBO；会覆盖所有 generic objects |

### 建议

0.3.2 不直接改 DH 底层。更稳妥的方向是：

1. 先做**自定义远景轨道渲染层**原型，只针对轨道，保留 DH 负责地形。
2. 用自建翻转/旋转矩阵绘制钢轨和枕木，枕木真正做到 1 个长方体，钢轨按分段旋转。
3. 自定义渲染层可直接使用 `standard_track.png` 的 UV，解决纯色和顶面细节问题。
4. 保留当前 DH 盒子实现作为回退/配置选项，等新渲染层在深度、雾、渐入和性能上验证通过后再替换。

如坚持让 DH 原生盒子支持旋转，则需要为 DH 3.3.3 编写版本锁定的 Mixin，成本明显高于自定义渲染层，不建议作为 0.3.2 的首选方案。


## 静态远景衔接

对齐轨道由统一自定义渲染器处理：普通直轨、45° 斜轨和坡道使用与弯道相同的 Create tie/leftSegment/rightSegment 部分模型生成直线贝塞尔几何，正常区块内的 TrackBlock 模型在客户端被隐藏，因此前景与远景、直线与弯道使用同一套模型和光照。长列车轨道保留 2:1 方块模型，以按区块烘焙的 VBO 绘制。


渲染阶段使用 `RenderLevelStageEvent.Stage.AFTER_WEATHER`。静态对齐轨道使用真实方块模型的区块 VBO 覆盖，正常区块模型保持可见；不使用隐藏原版 TrackBlock 的注入，也不使用额外的 DH 深度桥接着色器。
