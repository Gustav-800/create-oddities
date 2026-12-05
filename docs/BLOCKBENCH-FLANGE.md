# Blockbench 护套：当前单立方体方案

当前方案是一个 `8×8×8` 的实心轴承护套，不需要挖洞，也不需要四块板。

## 1. 准备模型

代码仓库已经准备好：

```
src/main/resources/assets/create_oddities/models/block/shaft_flange.json
```

工作区里的 `D:\常用\shaft_flange.json` 也已同步。

模型内容：

- 一个 cube
- 位置 `4, 4, 4`
- 尺寸 `8, 8, 8`
- 旋转 `0`

在 Blockbench 中重新打开这个 JSON 即可。

## 2. 两张纹理

需要两张 `8×8` 纹理：

```
shaft_flange        四个侧面
shaft_flange_axis   东/西两个端面
```

模型中已经设置好：

| 面 | 纹理 |
| --- | --- |
| 北 | `#side` |
| 南 | `#side` |
| 顶 | `#side` |
| 底 | `#side` |
| 东 | `#axis` |
| 西 | `#axis` |

当前 `shaft_flange` 已有灰色占位图；`shaft_flange_axis` 需要新建。

不要求画得复杂，纯色或简单边框都可以。

## 3. 在 Blockbench 中创建端面纹理

1. 打开导出的模型
2. 左侧 **纹理**
3. **创建纹理**
4. 名称：`shaft_flange_axis`
5. 尺寸：`8×8`
6. 用填充工具画一个与侧面不同的颜色
7. 关闭纹理编辑器

## 4. 检查 UV

进入 **UV** 编辑，逐个点六个面：

- 北/南/顶/底：应指向 `shaft_flange`
- 东/西：应指向 `shaft_flange_axis`

如果粉紫色，说明该面没有纹理。

模型的 UV 已经是 `0..8`，所以两张纹理都必须是 8×8；不要再用 16×16。

## 5. 导出

保存两张纹理：

```
shaft_flange.png
shaft_flange_axis.png
```

导出模型：

```
shaft_flange.json
```

## 6. 代码会做什么

- 东/西使用端面纹理
- 四个侧面使用侧面纹理
- Z 轴传动杆自动旋转 90°
- 护套仍然是一个实心轴承外壳

## 注意

不需要做洞，也不需要四块板。金属梁的参考方案就是中心实心轴承块。
