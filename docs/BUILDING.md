# 构建与测试 / Building and testing

从 0.2.2 起，Gradle 是正式构建方式；`build.ps1` 保留为本机离线备用。

## 版本号

版本只在 `gradle.properties` 的 `mod_version` 中维护：

```properties
mod_version=0.2.1
```

`build.gradle`、`build.ps1` 和 `neoforge.mods.toml` 都从它读取或通过 jar manifest 的 `Implementation-Version` 解析。

## Gradle 构建

需要 Java 21。

```powershell
.\gradlew.bat build
```

Linux/macOS：

```bash
./gradlew build
```

构建会：

- 从 Create Maven 获取 Create / Ponder / Flywheel / Registrate
- 从 Modrinth 下载 Aeronautics bundle，并只把其中 Simulated / Offroad 内嵌 jar 用于 `compileOnly`
- 运行 `src/test` 单元测试
- 生成主 jar 和 sources jar

产物：

```
build/libs/create-oddities-<version>.jar
build/libs/create-oddities-<version>-sources.jar
```

测试：

```powershell
.\gradlew.bat test
```

> Windows 上如果项目路径包含非 ASCII 字符，Gradle 测试 worker 可能报 `ClassNotFoundException`；CI 使用 ASCII 路径。发布构建仍可用 `build.ps1`。

## PowerShell 离线备用

```powershell
.\build.ps1 `
  -MinecraftDir "D:\PCL 正式版 2.10.3\.minecraft" `
  -ModsDir "D:\PCL 正式版 2.10.3\.minecraft\versions\航空学整合\mods"
```

`-ModsDir` 必须包含：

- `create-1.21.1-*.jar`
- `create-aeronautics-bundled-*.jar`

脚本从本机 jar 提取 Create / Ponder / Simulated 编译依赖，产物同样写入 `build/libs/` 和 `dist/`。

## 确定性构建

Gradle 和 `build.ps1` 都关闭了可变时间戳，并对 jar 条目排序；相同源码、相同依赖的重复构建应得到相同 SHA-256。

0.2.1 的已发布 jar 仍由旧脚本构建，SHA-256 保持：

```
0580DDD1262C174D90CEE501DA10A283445B951A7A61CC696EAA3953645553DD
```

从下一个版本开始，发布记录使用 Gradle 产物。

## CI

- `.github/workflows/build.yml`：push / pull request 运行构建和测试，并上传 jar
- `.github/workflows/release.yml`：推送 `v*` 标签后构建、校验版本并创建 GitHub Release

CurseForge 上传仍需人工执行。
