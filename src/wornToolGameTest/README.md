# Forge 1.20.1 磨损工具回归测试

在项目根目录运行 `gradlew.bat -PwornToolGameTest runWornToolGameTest`。测试任务启动专用 Forge 服务端，加载 MATC 1.6.0、Mystical Agriculture 7.0.24 和 Cucumber 7.0.16。安装包从 Modrinth 获取，也可预先放入 `build/issue176-mods`。

整机用例分别连接 AE2 合成 CPU 和 AdvancedAE 量子电脑，向超级装配矩阵请求 12 份精华。网络提供一颗磨损值为 7 的水晶、备用新水晶样板及足够的材料。用例检查合成计划、实际产物、最终磨损值及剩余原料。

JUnit XML 报告位于 `build/worn-tool-gametest/worn-tool-results.xml`。
