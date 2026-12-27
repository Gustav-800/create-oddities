# Create 多车厢测试列车蓝图

- 文件：`create_oddities_actor_test_train.nbt`（gzip 压缩的 StructureTemplate NBT，`DataVersion=3955`）
- 尺寸：61（X，整列车长）× 7（Y，高）× 9（Z，车宽）
- 车厢：3 节；每节 19×7×9，节间 2 格空气；每节起始 X 偏移为 0 / 21 / 42
- 方块总数：789；调色板：24；实体：0
- 仅包含车体结构：**y=0 整层留空给轨道/bogey 层**，车体从 y=1 开始；X 轴为车长方向

## 使用方式

1. 在足够长的笔直轨道上打印，蓝图本地 X 轴与轨道方向一致，本地 y=0 对齐轨道/bogey 层（每节地板在 y=1）。
2. 在每节两端中心线（本地 y=0、z=4）各放一个 `create:small_bogey[axis=x]`：
   - 车厢 0：`(3,0,4)`、`(15,0,4)`
   - 车厢 1：`(24,0,4)`、`(36,0,4)`
   - 车厢 2：`(45,0,4)`、`(57,0,4)`
3. 用扳手依次组装各节，连成一列测试列车。
4. 如果只想静态测试 actors/方块渲染，可以平地打印、不组装；运动相关项必须放置 bogey 并组装。

## 每节车厢布局（三节相同）

- 地板：`create:brass_casing` 边框，内部交替 `create:andesite_casing` 与 `minecraft:oak_planks`。
- 前部驾驶室（本地 x=13..17）：黄铜机壳框架 + 玻璃窗/玻璃车顶。
  - `(15,2,4)`：`create:controls`
  - `(14,2,4)`：`create:contraption_controls`
  - 车顶 `(14,6,2)`、`(16,6,6)`：`create:blaze_burner`
- 后部开放甲板（本地 x=1..12，行 z=2/4/6，列 x=2/4/6/8/10/12）：

| x | z=2 | z=4 | z=6 |
|---|---|---|---|
| 2 | `create:mechanical_drill` | `create:mechanical_saw` | `create:deployer` |
| 4 | `create:mechanical_roller` | `create:mechanical_harvester` | `create:portable_storage_interface` |
| 6 | `minecraft:chest` | `minecraft:barrel` | `minecraft:crafting_table` |
| 8 | `minecraft:furnace` | `minecraft:enchanting_table` | `minecraft:brewing_stand` |
| 10 | `minecraft:campfire` | `minecraft:lantern` | `minecraft:bell` |
| 12 | `create:blaze_burner` | `create:controls` | `create:contraption_controls` |

- 甲板侧边（本地 y=2，z=1/7）使用交替的 `minecraft:iron_bars` 与 `minecraft:glass`。
- 以上布局覆盖 Create actors、原版普通方块、原版方块实体渲染，以及玻璃/栏杆/透明材质遮挡。

## 车顶烟囱（每节 3 个，共 9 个）

三节车顶（本地 y=6、z=4）各放 3 个 `railways:smokestack_long`：

- 方块状态：`railways:smokestack_long[axis=x,enabled=true,part=single,powered=false,style=steel,waterlogged=false]`
- 方块实体：`railways:smokestack`，写入 `color`（DyeColor id）与 `isSoul`（`1b` 为灵魂火）

| 车厢 | 蓝图坐标 (x,y,z) | BlockEntity |
|---|---|---|
| 0 | (13,6,4) / (15,6,4) / (17,6,4) | white / red / yellow |
| 1 | (34,6,4) / (36,6,4) / (38,6,4) | blue / black / soul |
| 2 | (55,6,4) / (57,6,4) / (59,6,4) | white / red / yellow |

- `color`：white=0、red=14、yellow=4、blue=11、black=15。
- 灵魂火烟囱不写 `color`，只写 `isSoul=1b`。
- 烟囱可用来测试多烟囱/多车厢的远景烟雾渲染与剔除；也可在游戏内用染料/灵魂土重新染色。

## 性能测试建议

- 对比 1 节 / 2 节 / 3 节可见时的帧时间、FPS、GPU 负载与 actor 数量；
- 可只打印本蓝图的一节（每节 19 长，范围内 y=0 留空规则相同），或使用现有单节蓝图 `create_oddities_actor_test_carriage.nbt`；
- 若需要从干净状态开始，可用 `/fill` 清理测试区域后再打印。

## 重新生成

```powershell
python tools/generate_train_test_schematic.py
```
