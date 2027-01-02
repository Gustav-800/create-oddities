# Changelog

## 未发布

### Fixed

- **弯道与已有轨道重叠只扣成本、不剔除显示**：弯道（含 S 型）成本按曲线采样长度比例扣除与已有世界轨道折线（直线/弯道）重叠的部分；弯道曲线本身仍完整显示，不做显示剔除。直线段与已有世界直轨重叠时仍按上一版剔除显示并扣除成本。
- **弯道放置时的对齐轨道数量显示**：撤销上一版把曲线端点半格直轨染成对齐绿色的显示（曲线恢复整条原色/选中白色）。弯道预览有效时，信息行追加 `对齐轨道 N`，N 为按 Create 的 `end1Extent/end2Extent` 规则本次将额外放置的对齐直轨块数（按块计，含端点块→曲线端块；已存在于当前计划或已被已有世界直轨覆盖的块不计，两端重复块去重）。同时预估行在弯道预览期间显示 `已保存计划 + 本次预览弯道本体 + 新增对齐轨道块` 的总数。
- **弯道放置时的对齐轨道显示**：除 Create 规则下 extents 产生的绿色直轨引入段外，弯道两端轨道块内的半格直轨（块中心到曲线起点的 stub）也改用对齐直轨的绿色绘制（预览与已保存弯道均如此，选中时为白色）；预览与提交后的对齐直轨段在空白处可见。
- **重叠规则改为剔除规划线并扣成本**：已有世界轨道照常显示（不再隐藏灰线）；规划直线（含弯道 extents 引入的对齐直轨段）与已有世界直轨重叠的部分从地图上的规划线中剔除，仅保留非重叠区段；成本预估按轨道块中心逐块判断，已被已有对齐直轨覆盖的规划块不再计入标轨/长轨数量（与规划段共享块同样按坐标去重，长轨方向也按块中心序列判断）。规划线之间的重叠不再做屏幕去重（保持各自显示）。
- **预估不再显示“合计”**：标轨与长轨的建造成本口径不同，不能直接相加；预估行改为只显示 `标轨 N 长轨 M`（English: `Estimate: standard N long M`）。
- **S 型弯道等效半径拟合**：Create 对平行/反平行（S 型）弯道不给出半径；现按曲率符号变化定位拐点，把 S 型拆成两段普通弯道分别做最小二乘圆拟合，再按两段弧长加权平均作为等效半径，预览与选中信息显示该拟合值（拟合失败时才回退显示 ∞）。
- **规划线路与已有线路重叠时只显示一条**：已有轨道（灰线）绘制时按屏幕距离跳过被已保存规划直线/弯道以及当前直线、弯道预览（含弯道 extents 引入段）覆盖的像素；重叠区间只显示规划线的颜色（绿/粉/白），未重叠区间灰线仍照常显示，不再出现两条 2px 线错位重影。
- **修复 S 型（反向弯曲）弯道被误判无效**：Create 的 `BezierConnection` 对平行/反平行（S 型）弯道不计算单一等效半径，`getRadius()` 合法地返回 `0`；此前 `CreateCurvePlacement` 与 `TrackCurveGeometry.analyze` 要求半径 `> 0`，导致 S 型弯道预览/保存后一律报“弯道几何无效”。现只拒绝负值或非有限半径，`radius == 0` 视为合法（界面等效半径显示为 `∞`）；两个方向/吸附直线的 S 型弯道均可正常预览并保存后重建。
- **扳手批量拆除的选中状态自动取消**：每 tick 检查批删选择中的第一/第二段轨道方块是否仍为对齐轨道；若选中的轨道已被拆除（手动破坏、爆炸、其他模组或其他方式），立即移除服务端选择状态并向前端发送清空高亮包，同时提示“已取消该轨道的选中状态”，不会残留失效的高亮/预览。
- 修复站台轨道点位被错误外推的问题：`TrackEdge.getPosition(graph, d)` 的 `d` 是 0~1 的沿线比例，之前把方块距离直接传入，导致站台标志偏离轨道（如站台被画到轨道延长线上）。现在按 Create 自身的做法用 `getLocationOn(edge) / edge.getLength()` 换算后再取点；旧蓝图里写错的缓存轨道坐标（无 `trackFormat=2` 标记）会被忽略并在打开蓝图时由服务端按正确公式刷新。
- 修复空蓝图（尚无任何站台）无法添加第一个站台的根本原因：界面的鼠标点击处理先以 `data.range() == null` 提前返回，而范围由站台列表计算，没有站台的新蓝图（包括销毁旧蓝图后从创造物品栏取出的新蓝图）点击右侧站台列表的“添加”会被直接吞掉。现在范围校验只作用于地图交互，站台列表的添加/移除与范围无关，始终可点击。
- 修复站台标记显示位置：蓝图地图上的站台标志现绘制在 Create 站台在轨道上的真实点位（按 `edgeLocation` 与沿线距离 `position` 经 `TrackEdge.getPosition` 计算，弯道同样正确），不再绘制在站台方块中心；站台方块位置仍保留用于蓝图范围计算，旧蓝图打开时会自动刷新轨道点位。
- 修复“某站台被另一张蓝图添加后，在其他蓝图无法再添加”的问题：复制/共享同一蓝图 id 的物品会被服务端按 id 误认成背包里第一张、客户端也按 id 复用上一张的缓存，导致操作与显示都落到另一张蓝图。现在服务端优先按玩家实际使用（打开界面）的物品栏槽位定位蓝图，调查会话同样记录槽位；客户端每次打开蓝图界面都强制清空上一张蓝图的缓存并重新拉取当前物品的数据，各蓝图（含复制品）的站台与规划互不影响。
- 修复 Xero 地图接入只显示零星光点、大片透明的问题：Xero 地图纹理的 alpha 通道存储的是光照而非不透明度，现改为复用 Xero 自己的 WORLD_MAP 着色器（alpha 作为 light、输出不透明），使地表地图按 Xero 原版样式完整显示。
- 修复 Xero 地图接入中“某瓦片无可见已测绘区块时顶点缓冲为空”导致异常并整屏退回内置高程图的问题：先确认瓦片内有可见的已测绘区块再构造顶点缓冲。
- 修正 Xero 地图接入：固定读取 Xero 的地表图层（不再跟随其当前洞穴模式图层，避免出现“只显示某一高度以上”的稀疏洞穴图）；Xero 地表纹理只在蓝图已测绘的区块内绘制，未测绘区块仍保持不显示，测绘模式与测绘逻辑不变。
- 轨道规划蓝图地图接入 Xero 世界地图（Xaero's World Map）：检测到该模组且地图会话可用时，蓝图地图区域直接绘制 Xero 已记录的地表地图纹理（必要时自动向 Xero 请求加载所在区域），并继续叠加站台、范围框与玩家标记；未安装 Xero 时回退到内置高程着色图（高程图例与“地表 Y”读数仅在内置高程图模式下显示）。
- 蓝图范围改为近似对齐到整区块：原始范围先按原规则算出，再向外扩展到能够完全覆盖它的最小“整区块正方形”，四条边界都落在区块边界上。范围内的每个区块都完整包含、不再出现边界半截区块，地图边缘不会再出现空条带；测绘记录、绘制和清理统一按对齐后的范围进行。
- 修复蓝图地图边缘出现空条带的问题：范围边界与区块网格不对齐时，测绘扫描、地图绘制、高程统计和范围外清理改为按“区块是否与范围相交”判断，边界相交的区块（即使中心在范围外）也会被测绘并绘制；高程分位的统计只计入范围内部的采样点。
- 改进轨道规划蓝图的高程图：地表采样现在跳过空气、树叶/原木与无碰撞的花草，只取真实地面（或水面）高度，不再被植被干扰；高度图例移到高程图区域右侧的外部独立栏位（地图区域为其预留空间，不再遮挡地图）。地形数据格式版本升至 2：旧版（含草木高度）已测绘数据会被清空，需重新开启测绘生成新地图。
- 轨道规划蓝图测绘规则简化为：测绘开启期间每 10 tick 直接扫描玩家当前已加载视野，将位于蓝图范围内的未记录区块写入地表高程；不再区分区块是何时加载或是否曾离开过视野，关闭测绘即停止记录。
- 改进轨道规划蓝图地图表现：地表高程改用 5%~95% 分位范围并采用高对比度分带配色（极端高度不再拉平整体对比度）；地图上新增玩家当前位置与朝向标记；测绘中显示补测提示（开启时已加载的区块需卸载后重新加载才会记录）。
- 修复新建/切换世界（或重新进入同维度世界）后远景轨道仍渲染上一个世界遗留轨道几何的问题：远景曲线/直线渲染缓存现在同时区分客户端 `ClientLevel` 实例，并在客户端世界对象变化（进入/离开世界、切换维度）时清空轨道与远景列车缓存。

### Added

- **每节车厢转向架数量上限可配置**：服务端配置新增 `modules.train_track_editing_experience.max_bogeys_per_carriage`，范围 1~6、默认 2（原版硬编码上限）；`CarriageMaxBogeyMixin` 用该配置替换 Create `CarriageContraption.assemble` 中的 `bogeys > 2` 判定。配置界面已补充中英文标签「每节车厢转向架数量上限」。注：Create 的列车物理（`Carriage`）仍以每节车厢的首尾两个 `CarriageBogey` 驱动，本配置放开的是组装时允许包含的转向架方块数量上限；若需让站点组装正确处理 3 个及以上转向架，可能还需额外适配 Create 的站点配对逻辑。
- **轨道规划蓝图 M4 坡道工具**：新增「坡道」工具（工具栏重新排布为 直线/弯道/坡道/选择/撤销/重做）。选择坡道后点击起点与终点，两端点可处于不同整数方块高度；起点高度可用高度框与 −1/−0.1/+0.1/+1 调整，终点高度取自吸附位置（地面、已有或规划节点）；Q/E 切换终点朝向、Shift 同向、Ctrl 最平滑。`CreateCurvePlacement` 补齐 Create `TrackPlacement.tryConnect` 的高差规则（非平行转弯的 `turnSizeToFitAscend` 坡度上限、共线带高差连接的直轨伸缩与垂直坡道曲线、`curve_too_steep`/`ascending_s_curve` 拒绝）；`TrackCurveGeometry`/`TrackPlan` 现允许坡道端点不等高，坡道复用 `curves` 存储因此保存/删除/选中/撤销重做与成本扣除同样生效。预览与选中标签显示 `端点距离/上限  坡度`（千分比 ‰，区分上坡/下坡/平坡），转弯坡道同时显示等效半径，水平投影为直线的坡道不显示半径；对齐轨道数量与成本同样计算（extents 直轨引入段仍作为规划直段加入）。新增 `TrackCurveTest.rampPlacementAllowsDifferentEndpointHeights` 覆盖转弯坡道、存储重建、直线坡道、过陡拒绝与 S 型带高差拒绝。
- **弯道第二端朝向改用 Q/E 切换**：移除鼠标滚轮换向（滚轮恢复为纯地图缩放）；选择第二端时按 Q 向前一端方向、按 E 向后一端方向（或反之，两者循环 8 个对齐朝向）逐格切换第二端朝向，默认仍与第一端同向；第二端吸附直线/规划弯道端点时仍保持该直线方向，Ctrl 仍保留本体 maximiseTurn；高度输入框聚焦时不拦截 Q/E。
- **弯道第二端朝向与显示调整**：取消自由端点的自动择优朝向；设置第二个端点时，自由第二端默认与第一个端点同向，鼠标在端点可放置时滚动滚轮可按 8 个对齐轴向（16 向成对）逐格切换朝向（Shift 仍强制同向）；若第二端吸附到已有/规划直线或规划弯道端点，则强制保持该直线自身方向，滚轮不覆盖；Ctrl 继续按本体 maximiseTurn 走最平滑曲率分支。预览信息显示端2当前朝向标签。线段/弯道/预览的长度显示统一取整为整数。选中仍为同宽白色 2px 线条（此前已取消异色描边）。
- **弯道工具改用本体放置逻辑**：将 Create `TrackPlacement.tryConnect` 的水平弯道几何算法完整移植到 `CreateCurvePlacement`（轴翻转、端点轴与转角/急弯校验、`end1Extent/end2Extent` 直轨伸缩、`maximiseTurn` 分支），并继续使用 Create 的 `BezierConnection` 计算最终曲线、长度、等效半径；弯道端点按本体轨道块中心+原始格点轴保存，曲线从端点块边缘（raw axis × 0.5）起算，extents 产生的直轨引入段以绿色规划直线写入计划/预览。设置第二端点时按住 **Shift** 可将该端点轴锁定为与第一端点相同（平行/S 型连接），按住 **Ctrl** 传入本体 `maximiseTurn` 以获得最平滑曲率；自由端点自动在 16 向对齐轴中择优（Ctrl 时优先更大半径，否则更短）。修正选中描边偏移：直线与弯道选中时不再画异色白边，改为同宽同中心 2px 白色线条，未选中仍为直线绿色、弯道粉色 2px。修复高度小数导致弯道端点与轨道块高度错位，弯道端点要求整数方块高度。注意：旧版保存的弯道（旧轴向/端点语义）可能需要删除重画。
- **弯道工具反馈调整**：规划直线显示为绿色、弯道保持粉色，二者线宽统一（未选中 2px；选中白边由 4px 减为 3px）。弯道工具现在可以自由放置两个端点（已测绘区内按方块中心网格），靠近已有/规划直线节点或规划弯道端点时自动吸附并继承切线；未吸附的端点会从 16 向对齐方向中自动选出能构成最短合法 Create 弯道的切线，自由端点采用另一端高度以保持水平。规划直线时鼠标靠近规划弯道端点会自动吸附，且该直线方向锁定为与端点切线平行（两端都吸附到弯道端点时要求两切线平行，否则拒绝并提示）；弯道端点也可作为后续弯道/直线的吸附节点。含弯道端点的节点不再强制要求方块中心网格（仍须满足轨道方向/相切校验），高度调整会沿相连弯道同步保持两端同高。
- **轨道规划蓝图 M3：弯道工具（初版）**：规划页签新增“弯道”工具。端点自动吸附到已测绘范围内已有 Create 对齐直线上的每个方块节点，以及当前规划直线段上的每个方块节点，并继承直线切线方向；点击两个同高节点自动生成基于 Create `BezierConnection` 的弯道（沿用 Create 的曲线长度、等效半径与物品成本计算）。实时显示 `当前距离/上限`（上限取 Create 服务端配置 `maxTrackPlacementLength`，当前 1024）、等效半径；按 Create 基本规则校验（两端同高、切线收敛或平行偏移 S 弯、转向尺寸下限：直角 7 格/其他 3.25 格、路径全部位于已测绘范围、弯道切线仍与相连规划直线平行），无效弯道红色显示并禁止保存；支持选择、删除、撤销/重做与 NBT 持久化（`curves` 列表），弯道物品数计入建造成本预估的标轨一栏。已知限制：坡道工具未实现（弯道两端不同高会被拒绝）；未复刻 Create 放置时的自动端点伸缩/修剪，端点即所选直线节点；对齐数量/非对齐绿色统计尚未单独实现。
- **直线工具语义修正**：不同方向的直线必须通过弯道连接，因此直线模式不再吸附已有/规划轨道节点（悬浮点仅跟随鼠标并按方块中心网格定位，仍自动吸附16方向），并移除选择模式“双击直线段折弯”；节点拖动仍保持16向对齐。已有轨道仍作为独立图层显示（2px 灰白线）；弯道节点吸附到直线将在 M3 弯道工具中实现。
- **轨道规划蓝图交互增强**：直线模式空闲时持续显示随鼠标移动的规划吸附点（遇到已有/规划轨道节点自动吸附并变色，点击以该点为准）；选择模式拖动节点时自动按 16 方向吸附，保证所有相连段仍为合法 16 向水平直线（双邻接节点取两侧网格线交点同时满足两段）；选择模式双击直线段中间方块可生成内部节点并拖成折线（两段同时保持 16 方向吸附）；已有轨道线条宽度与规划线路同步为 2px。
- **轨道规划蓝图直线工具交互改进**：取消手动方向选择，按住拖动（或点击起点/终点）时根据拖动向量自动吸附最近的 16 方向；地图叠加显示世界已有 Create 轨道（仅已测绘范围内），已有/规划的每段对齐直线上的方块节点均可吸附（吸附到规划线段内部时自动拆分线段并共享新节点），直线两端不再绘制节点方块；重新压缩规划页签布局以适配小分辨率 GUI，修复信息文字与底部按钮重叠。
- **轨道规划蓝图 M2：直线工具**：新增“规划”页签与 16 向直线规划（8 个 Create 普通水平方向 + 8 个 2:1 长轨方向），支持点击起点/终点预览、方块中心网格吸附、起点/终点吸附到已有规划节点、水平同高锁定、默认地表+1 高度并可输入或按 ±0.1/±1 调整（经共享直线段传播）、选择/拖动节点、删除、撤销/重做（100 步）；实时显示普通/长轨/合计建造成本预估（含端点、共享节点去重）；蓝图数据格式升 3 并持久化节点/线段与计划修订号，保存计划经服务端按几何、范围与已测绘区块校验并以计划修订号做乐观锁。
- **轨道规划蓝图（初步实现，开发中）**：新增服务端模块开关 `modules.track_planning_blueprint`（SERVER 配置，默认开启）。
  - 新物品 `track_planning_blueprint`（模型/纹理引用 Create 蓝图与笔）；普通无序合成：`create:schematic_and_quill`（蓝图与笔）×1 + `create:track`（列车轨道）×1 → 轨道规划蓝图 ×1。开关关闭时配方不加载（需重新进入世界/重载数据包），已有物品无法使用，数据保留。
  - 蓝图数据独立、绑定单一维度：站台列表、已测绘区块与每区块 4×4 地表高度。地图界面无已添加站台时只显示“请添加站台”，不显示地图、不能开启测绘；支持站台搜索/添加/移除（只读 Create 已有站台，无吸附）。
  - 地图实际范围：按已添加站台计算轴对齐最小包围正方形；边长小于 3×3 区块（48 格）时直接取 48 格（不乘二），否则边长 ×2、中心不变。平移限制在范围内；最小缩放显示整个范围；最大缩放比例尺固定（因此缩放倍率上限随范围变化）。
  - 测绘：地图按钮开始/停止；“清理范围外测绘”手动按钮。只记录测绘开启之后、由玩家加载且位于实际范围内的区块；切换物品不停止，退出世界/切换维度自动停止。范围缩小时已记录数据保留（范围外暂不显示，之后可恢复），手动清理后需重新测绘。已测绘地表按高程深浅显示（越高越亮），悬停显示地表 Y。
  - 尚未实现（后续迭代）：直线/弯道/坡道规划工具、节点高度编辑、浮空/埋地标注与距离、对齐/非对齐着色、建造成本预估、已建造/仍缺失数量、建设模式全息预览。

### Fixed

- 修复单人游戏暂停时远景列车消失的问题：暂停期间集成服务端停止 tick，不再发送远景列车快照，客户端在 2 秒后把快照判为过期并清空远景渲染，导致区块卸载后的远景列车不再显示。现在客户端在暂停（含失焦自动暂停）期间保持最后一份快照与远景渲染，解除暂停后保留短暂宽限期等待新快照到达。

## 0.3.2 — 2026-12-29

### Added

- **DH远距离列车渲染优化**（`modules.distant_horizons_far_train_rendering`，CLIENT 客户端配置，默认启用）：一个客户端开关统一控制整条 DH 远景渲染系统；客户端向服务端订阅快照，服务端只向开启该开关的客户端发送快照。
  - 远景轨道：对齐轨道、2:1 长轨与贝塞尔弯道使用 Create 原版模型/纹理绘制，覆盖 DH 的 LOD 视距。
  - 远距列车：车厢、转向架（轮子/活塞动画）、机械结构、连接索与远景烟雾。
  - 服务端列车快照：为 DH 远景区域的车厢提供位置/姿态/结构/转向架数据。
  - 禁用时：停止渲染与快照发送、释放全部临时状态，并恢复 DH 原生轨道渲染/原版车厢渲染。
- **列车轨道编辑体验优化**（按 Create 惯例按职责拆分：预览线与 HUD 为 CLIENT 客户端配置；起点区块加载、扳手批量拆除及其上限为 SERVER 服务端配置；四项各自独立开关）：
  - `modules.train_track_editing_experience.placement_preview`：轨道放置预览线优化（贝塞尔预览着色、隐藏曲线端点色帽）。
  - `modules.train_track_editing_experience.aligned_track_count_hud`：对齐轨道数量 HUD。
  - `modules.train_track_editing_experience.keep_start_chunk_loaded`：保持起点 3x3 区块加载（含客户端缺失区块的预览回退）。
  - `modules.train_track_editing_experience.wrench_batch_removal.enabled`：扳手批量拆除轨道；`max_removed_blocks` 限制单次拆除的等效轨道数量（轨道方块各计 1，贝塞尔弯道按长度折算、至少 1；整数 0–128，默认 64，0 表示禁止拆除）。再次右键已选中的轨道可取消该轨道的选中状态（保留另一端作为起点），选中的轨道框以更深的红色显示。当选中方块为某段走向选中范围外的弯道端点时，该方块隐藏横向描线，弯道位于范围外的终点绘制外侧横向端帽。
- 0.3.2 性能与稳定性工作：远景渲染视锥剔除、远景烟雾独立渲染并修复与 DH 云/地平线的遮挡关系（深度足迹）、烟雾与轮子层 VBO 复用、轮子重建节流、反射与排序缓存等。

### Notes

- 0.3.2 新增的配置项统一到上述两个模块名下；0.3.1 及更早开发版中的 `modules.distant_horizons_track_lod`、`modules.wrench_track_removal` 等旧配置键已被移除。
- 两个新模块都是行为开关：禁用即时生效，不涉及注册表内容。
- `modules.distant_horizons_far_train_rendering` 为 CLIENT 客户端配置：控制本客户端是否渲染远景并向服务端订阅列车快照；关闭后不渲染并通知服务端停止向该客户端发送快照；若客户端收不到新快照，2 秒内自动清除旧快照并恢复原版显示。服务端不设独立开关，只向已订阅的客户端发送快照。远景轨道由客户端轨道图独立绘制，不依赖快照。
- 配置布局按 Create 本体原则重排：只保留 CLIENT（渲染/界面类）与 SERVER（玩法规则、限制与服务端行为）两个配置文件，移除 COMMON 配置；原先位于 COMMON 的 `modules.cable_blueprint` 移入 SERVER 配置（键名不变，旧 COMMON 文件不再生成）。
- 配置界面优化（Catnip）：只有一个开关的模块改为所属分组下的布尔值（去掉一层 `enabled` 子键），在 Create 配置界面中直接显示为开关，不再需要点进子界面；只有带附加选项的模块（`modules.speed_display` 的默认单位、`modules.train_track_editing_experience.wrench_batch_removal` 的数量上限）保留子界面。

## 0.3.1 — 2026-12-26

### Added

- Assisted track placement preview now distinguishes aligned and unaligned sections: straight/aligned portions keep Create's green preview, while Bezier curve portions are rendered in pink. Invalid placement keeps the original orange warning colour.
- Zero-length green endpoint caps are hidden on curves, so the green/pink preview boundary no longer overlaps.
- Curve previews now blend from green at each aligned endpoint into pink over a short transition (~2 blocks), so the green straight preview and pink curve meet smoothly.
- The HUD now shows the number of aligned tracks in the current preview (`Aligned tracks` / `对齐轨道`), useful when a large curve's aligned section is hard to see. The text is centred just above the action bar ("valid connection") message, avoiding the sprint tip below it.
- While a start point is selected for assisted track placement, the server keeps a 3×3 chunk area around the start block loaded. The ticket is released on placement, cancellation, switching away from the track item, player leaving, or server stop. The client preview falls back to the stored `ConnectingFrom` data when the start chunk is outside view distance.

### Fixed

- A placed Bezier curve now renders from the loaded endpoint when the primary/start chunk is unloaded. This was an intermediate fix; final 0.3.1 rendering uses the client track graph for all curves.
- Curve rendering is unified through the already-synced client track graph (`CreateClient.RAILWAYS`); endpoint block entity curve rendering is suppressed. A curve is visible from any point along it, independent of endpoint chunks and Create's 192-block TrackRenderer view distance.
- Create's Xaero World Map train-map overlay now rasterises non-45 straight edges with their actual slope. 2:1 Long Train Track edges no longer appear as offset 45-degree lines.
- The aligned-track HUD count uses the straight extension counts (`end1Extent + end2Extent`), avoiding an off-by-one when the start chunk is not loaded on the client.

### Notes

- Preview colours, the HUD, endpoint curve rendering and the Xaero map fix are client-side.
- The start-chunk ticket is a temporary server-side region ticket: it is not saved and never becomes a permanent forced chunk.
- No new registry entries are added in 0.3.1; all 0.3.0 Long Train Track content remains unchanged.

## 0.3.0 — 2026-12-20

### Added

- Long Train Track (`create_oddities:long_train_track`): a 2:1 track with `√5` length, four sleepers, custom block/item and a 2 Create tracks → 1 Long Train Track recipe.
- Eight directed orientations with matching OBJ models, collision shapes, selection shapes and custom 26.565° selection outline.
- Straight batch placement through Create's normal track selection flow; target orientation follows the player's look.
- Curve/slope connections with ordinary Create tracks, train traversal (including Loconautics physical trains), station targeting and wrench relocation.
- Loot table for the long track; tagged `minecraft:mineable/pickaxe` and `create:block/tracks` related tags.
- Unit contract tests for long-track models, blockstate, recipe, loot, tags and mixins.

### Fixed

- Long-track endpoints are now discoverable by Create's `TrackNodeLocation` graph walker via a 3×3 neighbor expansion.
- Long-track curve placement item cost is scaled by `√5`; ordinary track costs are unchanged.
- Station overlay orientation now uses the long track's real 2:1 axis instead of the `PD` placeholder's 45° axis.
- Survival wrench removal and pickaxe drops work; direct mining still obeys Create's tool requirement.

### Notes

- Long tracks are still static blocks, not arbitrary-angle Bezier anchors; the eight directions cover the same four 2:1 axis lines in both directions.
- Like ordinary diagonal Create tracks, stations cannot disassemble or assemble trains on a long track.
- The long-track OBJ geometry is a heavily modified derivative of Create's train-track geometry; Create textures are referenced at runtime and are not copied into the jar.
- Known cosmetic limitation: the curve-to-long-track sleeper phase is not fully matched to Create's curve tie sampling.

## 0.2.2 — 2026-12-05

### Added

- Encased-shaft-in-fence technical block: right-click a vanilla fence/bars or Create metal bars with a Create shaft to combine them.
- The block keeps the original fence/bars appearance, connection model and waterlogged state; it has no BlockItem and does not appear in the creative inventory.
- A compact 8x8x8 authored bearing sleeve hides the fence/shaft intersection; axis ends and side faces use separate UV regions.
- Supported blocks: all vanilla fences/bars and Create andesite/brass/copper bars.
- Common/server config `modules.fence_encased_shaft.enabled`.

### Changed

- **信息标签文案按用户最终格式定稿**：信息标签去掉标点改空格（必要时多空格）；弯道预览第二行改为 `端点距离 x/上限  等效半径 r`，对齐轨道恢复为 ` 对齐轨道 N`；无效提示恢复为 `不可用：…`/`无效：…`/`线段无效：…`，吸附提示恢复为 `靠近已有/规划直线节点以吸附`；选中弯道改为 `弯道  长度 L  数量 N` / `等效半径R  端点距离D/上限`；直线预览起点信息改为 `起点  X x Z z Y y` 并在预览时追加同格式的 `  终点  X x Z z Y y` 坐标，直线预览第二行改为 `预览  方向WNW(长轨)  长度L  数量N`；选中节点与直线段恢复原文案。
- **信息文字自动换行不再截断**：右侧功能说明按面板宽度自动折行（优先在空格/标点处断行，否则按字符断开），并让它下方的预估、计划状态、错误与消息行自动顺延；地图内浮动标签同样按地图可用宽度自动折行，不再用 `plainSubstrByWidth` 截断长文案。本次不改动文案内容。
- **浮动标签文案更易懂、背景更透明**：节点/线段/弯道/预览信息改为直白句子（如“端点距离 338.8 格（上限 1024 格），等效半径 459.4 格”“预览：WNW 方向，长轨 2:1，长度 107 格，共 48 块”“直线段：ESE 方向，标轨，共 30 块，长度 42 格，高度 Y 63.0”“节点 (X 360, Z -336)，高度 63.00”），弯道 extra 对齐段写为“另需新铺对齐直轨 N 块”；英文同步更新。浮动标签背景与边框 alpha 进一步降低（0xA8/0x8A → 0x6E/0x56），文字保留阴影可读。
- **右侧功能说明常显与浮动标签样式**：右侧信息栏现在无论是否选中/预览地图元素都始终显示当前工具的功能说明（直线/弯道/选择）；去掉直线起点信息里的“（点终点）”后缀（English: (click end)）；浮动标签样式改轻薄：内边距与偏移缩小、背景更透明、文字加阴影，减少对地图线路的遮挡。
- **浮动信息与文案细节**：弯道预览信息中的“端2”改为“终点”（English: end）；工具功能说明（直线/弯道/选择/测绘提示）保留在右侧面板原位置显示；地图内的节点/线段/弯道/预览浮动标签整体限制在地图矩形内——鼠标移出地图范围时锚点吸附到最近的地图边缘、标签也停留在边缘，不再跑到右侧面板区域；标签靠近地图边缘时自动翻转方向保持在图内。
- **轨道信息改为跟随节点/轨道段的浮动标签**：节点、直线段、弯道与当前预览的信息（原右侧面板的 info1/info2 两行）不再堆在右侧，改为在地图内以半透明浮动标签显示：选中节点时锚定在该节点旁，选中线段时锚定在段中点，选中弯道时锚定在弯道端点中点；直线预览与弯道预览（含长度/距离/半径/对齐轨道数量等）跟随鼠标指针显示；标签会避开屏幕边缘。右侧面板只保留高度输入、整体预估成本、计划状态与错误/消息。
- Updated the mod icon and added an uncropped MC百科 cover.
- Gradle is now the canonical build; `build.gradle` resolves Create/Ponder/Flywheel/Registrate and uses Aeronautics only as compile-only input.
- Version is maintained in `gradle.properties`; the TOML version resolves from the jar manifest.
- Deterministic jar output for both Gradle and `build.ps1`.
- Added unit tests, packaging checks, GitHub Actions build and tag release workflows.

### Notes

- 0.2.2 is still an early-development 0.x build.
- The technical block is created by conversion only. Breaking it returns the original fence/bars and the shaft; wrenching removes only the shaft and leaves the fence/bars in place.
- Left-click returns both parts; a wrench removes only the shaft and keeps the fence/bars in place.
- R1 (rail angles) remains scheduled separately.

## 0.2.1 — 2026-11-28

### Added

- Create: Crafts & Additions wire nodes are preserved when printing Create blueprints.
- CCA wire endpoints are rotated/mirrored with the blueprint in both the deployed hologram and the printed result.
- CCA is an optional dependency; the cable module and its mixins are skipped when it is absent.
- Common config: `config/create_oddities-common.toml` with `modules.cable_blueprint.enabled`.

### Changed

- The cable module uses COMMON config so client preview and server printing use the same switch.
- `build.ps1` now writes a fixed jar timestamp; repeated builds of the same sources produce the same SHA-256.

### Notes

- 0.2.x is an early-development version.
- The deployed-blueprint hologram and the printed result support mirrored and rotated blueprints.
- The shaft encasing feature is a technical block and does not appear in the creative inventory.

## 0.2.0 — 2026-11-28

### Added

- Module framework: each feature is an `OddityModule` with availability, enable/disable and initialization checks.
- Client config `config/create_oddities-client.toml` and server config `config/create_oddities-server.toml`.
- Per-sensor unit selector on the Aeronautics velocity sensor: side value box opens Create's native `ValueSettingsScreen`.
- Units: m/s, km/h and knots. The setting is stored per block entity and synced through Create's value-settings packet.
- Speed-display conversion covers the max-speed value box, the display-link output and the Cyber Goggles tooltip.
- Max-speed setting limits are unit-specific: 50 m/s, 180 km/h, 100 kn; the slider shows six equal milestones.
- Module manager logs disabled/unavailable modules and isolates initialization failures.

### Changed

- Typewriter keyguard migrated into the module framework.
- Typewriter can be disabled via `modules.typewriter_keyguard.enabled`.
- Speed-display module is server-side data; `modules.speed_display.default_unit` only supplies the default for new sensors.
- Speed sensor logic now runs on both sides; typewriter code remains client-only.

### Notes

- CBCAT already provides `disablePhysicRework` (default true); use that upstream config instead of a duplicate toggle.
- Because the vanilla max-speed value is an integer, 100 kn (51.44 m/s) uses 51 m/s for the redstone full-scale threshold.
- Create Oddities config-menu labels are localized through a small Catnip label Mixin; other mods' labels are untouched.
- Content modules will freeze their enabled state at world load; the lifecycle contract is documented in `docs/MODULE-LIFECYCLE.md`.
- This is an early-development build.

## 0.1.2 — 2026-11-22

### Fixed

- Keys outside the typewriter's 68 bindable keys are now passed through while the
  typewriter is active. This restores screenshots, fullscreen and the other
  function-key actions. The bindable set remains the 68 keys exposed by Simulated's
  key editor; F1-F12, Insert, Home, numpad, PrintScreen and media keys are not captured.
- F3 debug combos now work: while F3 is held, the second key is passed through
  instead of being captured by the typewriter.
- Esc still exits the typewriter; F11 still toggles fullscreen.

### Changed

- Updated `neoforge.mods.toml` description to the 0.1.2 behavior.
- Updated README, issue template and release metadata for the current dependency
  policy (only Create is required; Create: Aeronautics / Simulated is optional).

## 0.1.1 — 2026-11-21

### Fixed

- F11 now toggles fullscreen while the typewriter is active. The event is handled
  at the head of `KeyboardHandler#keyPress` and cancelled, so Simulated's later
  handler cannot consume it.
- F3 remains explicitly available for debug combos; the old F11 constant
  accidentally pointed at F3 (292) instead of F11 (300).
- F2 is no longer a special exception; the declared allowed keys are Esc, F3 and F11.

### Changed

- Project renamed to **Create Oddities / 机械动力：奇思妙想**.
- Internal mod id changed from `every_key_a_gem` to `create_oddities`.
- Create is now the only required mod dependency; Simulated is optional and the
  typewriter module disables itself when Simulated is absent.
- Scope expanded from the typewriter keyguard to a modular collection of fixes,
  tweaks, and additions for Create and its addons.
- Updated the README with the module/config/dependency policy.

## 1.0.0 — 2026-10-18

### Added

- Client-side keyguard for the Create: Aeronautics wireless redstone typewriter.
- Keyboard events are claimed at the head of `KeyboardHandler#keyPress` while the
  typewriter is active or while binding a key from a typewriter item.
- Keys are forwarded to Simulated's typewriter handler before being cancelled.
- `Esc` exits the typewriter; `F2` and `F11` remain available.
- Reflection-based Simulated integration: the addon fails open if the installed
  Simulated version changes its API.

### Requirements

- Minecraft 1.21.1
- NeoForge 21.1.228+
- Create: Aeronautics 1.3.2+ (Simulated 1.3.2+)
- Client only
