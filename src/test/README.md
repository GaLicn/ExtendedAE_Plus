# 测试目录

- `java/`：智能翻倍基准及所有 Forge GameTest 的 Java 源码。
- `resources/machine-batch/`、`resources/worn-tool/`：两组测试模组各自的描述文件和测试数据。
- `machine-batch-gametest.gradle`、`worn-tool-gametest.gradle`：两组测试的源集和服务端运行配置。

两组 GameTest 共用 Java 源码目录，各自的源集按测试类筛选，并使用独立的模组资源和服务端运行配置。运行命令及依赖说明分别见 `machine-batch-gametest.md` 和 `worn-tool-gametest.md`；普通 `gradlew.bat build` 不会编译或运行 GameTest。

GameTest 完成后应检查对应的 JUnit XML 报告，确认其中没有 `failure` 或 `error`；Gradle 任务成功只表明已生成包含测试用例的报告。
