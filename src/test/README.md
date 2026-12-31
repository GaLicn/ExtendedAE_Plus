# 测试目录

- `java/`：智能翻倍基准及两组 NeoForge GameTest 的 Java 源码。
- `resources/machine-batch/`、`resources/issue176/`：两组测试各自使用的结构和配方数据。
- `machine-batch-gametest.gradle`、`issue176-gametest.gradle`：两组测试的源集和服务端运行配置。

两组 GameTest 共用 Java 源码目录，各自的源集按测试类筛选，并使用独立资源和运行目录。运行命令及依赖说明分别见 `machine-batch-gametest.md` 和 `issue176-gametest.md`；普通 `gradlew.bat build` 不会编译或运行 GameTest，但会运行智能翻倍基准。两组 GameTest 不能在同一次 Gradle 调用中同时启用。

GameTest 完成后应检查服务端日志中的测试汇总；生成 JUnit XML 的测试还应检查报告，确认其中没有 `failure` 或 `error`。
