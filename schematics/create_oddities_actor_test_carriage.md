# Create 测试车厢蓝图

- 文件：`create_oddities_actor_test_carriage.nbt`（gzip 压缩 Structure NBT，`DataVersion=3955`）
- 尺寸：19（X，车长）× 7（Y，高）× 9（Z，车宽）
- 方块数：260；调色板：23
- 本蓝图只包含车厢本体：**不含轨道、不含 bogey 方块**，本地 `y=0` 整层留空给轨道/bogey。

## 使用方式

1. 在笔直轨道上打印，蓝图本地 X 轴与轨道方向一致，Z 轴为横向。
2. 将蓝图本地 `y=0` 对齐轨道/bogey 层；车厢地板在 `y=1`。
3. 在车厢两端中心线本地坐标 `(3, 0, 4)` 和 `(15, 0, 4)` 各放一个 `create:small_bogey`（`axis=x`），再用扳手组装成列车。
4. 若只想静态测试 actors/方块渲染，可直接在平地打印，不组装列车；但列车运动相关项必须放置 bogey 并组装。
5. 部分原版方块实体默认没有内容（箱子/熔炉/酿造台为空）；烈焰人燃烧室可右键投喂燃料以测试火焰/帽子状态。

## 布局

- 前部驾驶室 `x=13..17`：黄铜机壳框架 + 玻璃窗/玻璃车顶。
  - `(15,2,4)`：`create:controls`（原版列车驾驶台操纵杆）
  - `(14,2,4)`：`create:contraption_controls`
  - 车顶 `(14,6,2)`、`(16,6,6)`：烈焰人燃烧室
- 后部开放甲板 `x=1..12`，列坐标 `x=2,4,6,8,10,12`，行坐标 `z=2,4,6`：

| x | z=2 | z=4 | z=6 |
|---|---|---|---|
| 2 | `create:mechanical_drill` | `create:mechanical_saw` | `create:deployer` |
| 4 | `create:mechanical_roller` | `create:mechanical_harvester` | `create:portable_storage_interface` |
| 6 | `minecraft:chest` | `minecraft:barrel` | `minecraft:crafting_table` |
| 8 | `minecraft:furnace` | `minecraft:enchanting_table` | `minecraft:brewing_stand` |
| 10 | `minecraft:campfire` | `minecraft:lantern` | `minecraft:bell` |
| 12 | `create:blaze_burner` | `create:controls` | `create:contraption_controls` |

- 甲板侧边 `y=2, z=1/7` 用交替的 `minecraft:iron_bars` 与 `minecraft:glass`；驾驶室外墙和车顶使用玻璃，便于验证 actors/方块实体与透明、裁切材质之间的遮挡关系。
- 地板：`create:brass_casing` 边框，内部交替 `create:andesite_casing` 与 `minecraft:oak_planks`。

## 覆盖项

- Create actors：操纵杆（驾驶室内 + 开放甲板各一个）、装置控制（两处）、烈焰人燃烧室（三处）、钻孔机、圆锯、机械手、滚筒、收割机、便携式存储接口。
- 原版普通方块：玻璃、铁栏杆、橡木木板、萤石灯（灯笼）、灵魂/普通营火等。
- 原版方块实体渲染：箱子、木桶、工作台、熔炉、附魔台、酿造台、营火、灯笼、钟。
- 可用此蓝图统一测试：车内被外壳/玻璃遮挡、车顶外露、旋转/裁切几何、透明材质、原版 BE 渲染，以及远景模型与近景切换时的遮挡。

## 重新生成

```powershell
python tools/generate_carriage_test_schematic.py
```