# CurseForge 发布操作手册

> **历史版本说明**：本文以下步骤最初按 0.1.2 编写；0.3.0 已通过旧版作者 Upload API 上传，文件 ID `10448312`；0.3.1 已上传，文件 ID `10604695`。本手册保留为人工后备流程。
>
> **0.3.1 备注**：使用 Upload API 时，`metadata.gameVersionNames` 需要同时包含 `"Client"`、`"Server"`、`"1.21.1"`、`"NeoForge"` 和 `"Java 21"`。0.3.0 上传时漏了 Java 21；0.3.1 上传已包含 Java 21。Upload API 不能修改项目级 Description；Core API 目前也只有一个 `GET /v1/mods/{modId}/description` 读取端点，没有更新端点，因此项目介绍需要在 CurseForge 网页后台手动更新（文本见 `docs/curseforge-description.md`）。CurseForge for Studios 的 UGC API 属于游戏集成接口，不适用于本 Minecraft 项目。

按顺序做，不要跳步。CurseForge 的页面文字可能是英文，下面括号里是中文含义。

## Core API Key 与两种令牌

作者上传令牌和 Core API key 不是同一种东西：

| 用途 | 获取位置 | 请求头 | 格式 |
| --- | --- | --- | --- |
| 上传/更新文件（旧版 Upload API） | `authors.curseforge.com/#/settings/api-tokens` | `X-Api-Token` | 36 字符 UUID |
| 读取项目/文件信息（Core API） | `console.curseforge.com` | `x-api-key` | 通常以 `$2a$10$` 开头 |

Core API key 生成步骤：

1. 打开 <https://console.curseforge.com/> 并登录。
2. 首次使用按页面提示接受开发者条款；若没有组织，创建一个 Organization（API key 属于组织）。
3. 打开 <https://console.curseforge.com/#/api-keys>。
4. 点击创建 API Key，命名并复制生成的值；它通常以 `$2a$10$` 开头。
5. 保存到本地 `.secrets/curseforge-core-api-key.txt`（该目录已被忽略），不要提交。
6. PowerShell 中必须用单引号或 `$` 转义，例如 `$env:CURSEFORGE_API_KEY = '$2a$10$...'`，否则 `$` 会被当成变量展开。

测试读取：

```powershell
$key = (Get-Content '.secrets\curseforge-core-api-key.txt' -Raw).Trim()
Invoke-RestMethod -Uri 'https://api.curseforge.com/v1/mods/1820521/description' -Headers @{ 'x-api-key' = $key }
```

> Core API 的官方 REST 文档目前只有 `GET /v1/mods/{modId}/description`（读取完整描述），没有 `PATCH`/`PUT` Mod 描述的端点。它不能用来更新项目 Description。

## 0. 准备材料

| 材料 | 文件 |
| --- | --- |
| jar | `D:\常用\MC模组开发\create-oddities\build\libs\create-oddities-0.3.1.jar` |
| 项目头像 | `src\main\resources\icon.png`（512×512） |
| 项目简介 | `docs\curseforge-description.md` |
| 源码 | `https://github.com/Gustav-800/create-oddities` |
| 问题反馈 | `https://github.com/Gustav-800/create-oddities/issues` |
| 许可 | MIT |

先确认 jar 是最新的 0.3.1：

```
大小：164,426 字节
SHA-256：06452CE44BDDF5091C2FB8F885293252B327A5F8962E1776A972EAEC341FBE77
```

---

## 1. 登录作者后台

打开：

```
https://authors.curseforge.com/
```

用 CurseForge 账号登录。第一次进入作者后台会要求：

- 同意 Author Terms（作者条款）
- 填写作者资料 / 收款信息（可以不填收款，除非你要变现）
- 验证邮箱

完成后进入 **Projects** 页面。

---

## 2. 创建项目

点 **Create a Project**（创建项目），选择：

| 字段 | 填写 |
| --- | --- |
| Game | Minecraft |
| Project type | Mods |
| Name | `Create Oddities` |
| Summary | `A modular companion for Create: fixes, tweaks, and the occasional new machine.` |
| Categories | `Technology` + `Utility & QoL`（以页面实际分类为准） |
| License | MIT License |
| Source URL | `https://github.com/Gustav-800/create-oddities` |
| Issues URL | `https://github.com/Gustav-800/create-oddities/issues` |
| Project avatar | `src\main\resources\icon.png` |

### Description（项目介绍）

打开 `docs\curseforge-description.md`，把 **Create Oddities** 那一整段英文复制进 Description。

CurseForge 的编辑器是富文本：

- 标题用工具栏的 Heading
- 列表用项目符号按钮
- 不要直接粘贴 Markdown 的 `#`、`**`
- 粘贴后检查一次排版

中文段落可以放在英文后面，也可以不放；CurseForge 主要面向英文用户。

### 可见性

- Visibility：**Public**
- Comments：可以打开
- 其他选项保持默认

保存项目。

---

## 3. 上传 0.3.1 文件

进入项目 Dashboard → **Files** → **Upload File**（上传文件）。

| 字段 | 填写 |
| --- | --- |
| File | `build\libs\create-oddities-0.3.1.jar` |
| Display name | `Create Oddities 0.3.1`（显示名不带 `.jar` 后缀） |
| Release type | `Beta`（0.x 早期开发阶段） |
| Game version | `1.21.1` |
| Mod loader | `NeoForge` |
| Environment | `Client` |
| File name | 保持 `create-oddities-0.3.1.jar` |

### Changelog

复制 `CHANGELOG.md` 的 0.3.1 段：

```
0.3.1 — 2026-12-26

Added
- Two-colour assisted track placement preview with green-to-pink gradient.
- Aligned-track HUD count, temporary 3x3 start-chunk loading, client preview fallback.

Fixed
- Unified client-track-graph curve rendering from any point along long curves.
- Xaero train-map overlay now draws 2:1 long-track edges with their real slope.
```

### Dependencies（依赖关系）

在文件的依赖设置里添加：

| 项目 | 类型 |
| --- | --- |
| Create | **Required**（必需） |
| Create: Aeronautics | **Optional**（可选） |

不要添加其他附属为必需；当前 0.3.1 只硬依赖 Create。

### 保存并提交

点 **Upload / Save**。

CurseForge 会：

1. 扫描 jar
2. 检查项目资料
3. 新项目/新文件可能进入人工审核

审核期间不要重复上传同一个文件。等邮件或项目 Dashboard 状态变化。

---

## 4. 审核通过后

拿到项目链接，例如：

```
https://www.curseforge.com/minecraft/mc-mods/create-oddities
```

然后：

1. 把 CurseForge 链接补进 README 的 Links 区
2. 把 CurseForge 项目 ID 补进 `docs/metadata.md`（可选）
3. MC百科条目里增加 CurseForge 下载链接（你自己改）
4. 如果你愿意，再发一个 GitHub Release `v0.3.1`，附件用同一个 jar

---

## 5. 常见卡点

### 创建项目按钮灰色

- 没同意 Author Terms
- 邮箱没验证
- 作者资料没填完

### 上传文件后一直 Pending

- 新作者/新项目常见，等 1–3 个工作日
- 检查邮箱有没有 CurseForge 的补充材料要求

### 文件被拒

常见原因：

- jar 里缺少 `META-INF/neoforge.mods.toml`
- 项目描述与 jar 内容不符
- 使用了别人的素材/代码但没有许可说明
- 版本号或依赖写错

我们的 jar 已包含：

```
META-INF/neoforge.mods.toml
create_oddities.mixins.json
dev/createoddities/*.class
icon.png
```

### 依赖里搜不到 Create

在依赖搜索框输入项目名 `Create`，选择 CurseForge 上的 Create 项目；不要选成 `Create: Aeronautics`。

---

## 6. 项目创建后要记下的信息

| 信息 | 值 |
| --- | --- |
| Project name | Create Oddities |
| Slug | `create-oddities` |
| Project ID | 创建后填写 |
| Latest file | `create-oddities-0.3.1.jar` |
| Game version | 1.21.1 |
| Loader | NeoForge |
| License | MIT |



