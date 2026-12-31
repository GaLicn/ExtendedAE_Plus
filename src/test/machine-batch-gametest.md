# Forge 1.20.1 智能翻倍 GameTest

使用 Java 17，在仓库根目录执行以下命令。默认开发档位使用项目的 Forge 47.4.3 和 AE2 15.4.10。

```powershell
.\gradlew.bat -PmachineBatchGameTest -Puse_Xei=none runMachineBatchGameTest
.\gradlew.bat -PmachineBatchGameTest -PmachineBatchProfile=none -Puse_Xei=none runMachineBatchGameTest
.\gradlew.bat -PmachineBatchGameTest -PmachineBatchProfile=mekanism -Puse_Xei=none runMachineBatchGameTest
.\gradlew.bat -PmachineBatchGameTest -PmachineBatchProfile=lightning -Puse_Xei=none runMachineBatchGameTest
.\gradlew.bat -PmachineBatchGameTest -PmachineBatchProfile=neoeco '-Pforge_version=1.20.1-47.4.20' -Puse_Xei=none runMachineBatchGameTest
```

- `all` 覆盖 AE2、ExtendedAE、AdvancedAE、Mekanism、热力系列、Ender IO、工业先锋、Applied Flux、Ars Énergistique 和 Applied Pneumatics。测试包括整份派发、尾批重试、机器更换、旧档数据、公开计划和合成锁。
- `core` 运行 AE2、ExtendedAE、AdvancedAE、Mekanism 与 Applied Mekanistics 的核心回归。`machines` 在此基础上加入热力系列、Ender IO 与工业先锋。
- `none` 检查 Mekanism 和相应的 Applied 附属均缺席的运行环境。`mekanism` 保留 Mekanism，检查缺少 Applied 附属时的兼容性。
- `lightning` 以 AE2 闪电科技 2.1.4 和 Thunderbolt Core 2.0.5 验证 1,024 个苍穹超导丝订单，包含首批、拆放工厂、补回掉落原料、整单入库和闪电消耗。
- `neoeco` 以 NeoECO 20.5.10 检查普通 AE2 规划的自动分批、ECO 规划结果的精确登记和 ECO 计算系统实际执行。

各开发档位的 JUnit XML 位于 `build/machine-batch-game-<档位>/machine-batch-results.xml`。

## Forge 正式包测试

在仓库根目录生成已重映射的 EAEP 正式包、测试模组和原始测试依赖。

```powershell
.\gradlew.bat -PmachineBatchGameTest -PmachineBatchProfile=production '-Pforge_version=1.20.1-47.4.20' -Puse_Xei=none stageMachineBatchProduction
```

将 `build/machine-batch-production/mods` 中的 JAR 放入独立的 Forge 47.4.20 服务端测试实例。使用该实例的 `win_args.txt` 启动 GameTest。服务端经过正常许可设置后，在实例目录执行以下命令。

```powershell
java -Xmx3G "-Dforge.gameTestServer=true" "-Dforge.enabledGameTestNamespaces=eap_machine_batch_test" "@libraries/net/minecraftforge/forge/1.20.1-47.4.20/win_args.txt" nogui
```

正式包测试保留常规机器回归，并加入 GTCEu 1.4.6 的 LV 搅拌机与 Applied Botanics 的稀释魔力池。GTCEu 和热力系列使用原始发布包内嵌的依赖，Applied Botanics 使用 Forge 正式专服的客户端引用校验逻辑。报告位于服务端实例根目录的 `machine-batch-results.xml`。
