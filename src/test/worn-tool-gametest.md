# Forge 1.20.1 磨损工具回归测试

在项目根目录运行 `gradlew.bat -PwornToolGameTest runWornToolGameTest`。测试任务启动专用 Forge 服务端，沿用开发运行时的 Mystical Agriculture 7.0.24 和 Cucumber 7.0.16，并额外加载 MATC 1.6.0。Gradle 从 Modrinth 获取模组，也可将 `matc-1.6.0.jar` 预先放入 `build/issue176-mods`。

整机用例覆盖裸 AE2 合成 CPU、16x / 64x / 1024x 协处理器和 AdvancedAE 量子电脑。单混合核心提供 512 并行。64x 协处理器下的 80 份订单分为 65＋15，1024x 协处理器下的 530 份订单分为 512＋18。混合任务用例检查普通任务占用的 CPU 额度、耐久批实际占用的线程，以及预算耗尽后留在 CPU 中的材料。

测试同时核对产物、最终水晶磨损和剩余原料，覆盖同一矩阵接收多笔耐久批、满载拒单、旧存档恢复和结构重组。MATC 会覆盖神秘农业的精华配方，因此测试命名空间保留了使用普通注魔水晶标签的配方。

JUnit XML 报告位于 `build/worn-tool-gametest/worn-tool-results.xml`。
