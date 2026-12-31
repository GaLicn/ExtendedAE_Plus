# NeoForge 1.21.1 智能翻倍 GameTest

使用 Java 21，在项目根目录执行以下命令。测试运行目录位于 `build/machine-batch-game-<档位>`，日志位于该目录的 `logs/latest.log`。

```powershell
.\gradlew.bat -PmachineBatchGameTest -Puse_Xei=none --no-configuration-cache runGameTestServer
.\gradlew.bat -PmachineBatchGameTest -PmachineBatchOptionalMods=none -Puse_Xei=none --no-configuration-cache runGameTestServer
.\gradlew.bat -PmachineBatchGameTest -PmachineBatchOptionalMods=mekanism -Puse_Xei=none --no-configuration-cache runGameTestServer
```

- 默认 `all` 档位包含 Applied 附属资源及 Mekanism 机器测试，需要下列额外 JAR。
- `none` 排除 Mekanism、Applied Mekanistics 和 Applied Flux，并跳过依赖这些模组及其他 Applied 附属的测试类。
- `mekanism` 保留 Mekanism，排除 Applied Mekanistics 和 Applied Flux，并跳过依赖 Applied 附属的测试类。

三个档位均运行基础智能翻倍、混合输入、样板设置、第三方机器和 AE2 闪电科技测试。Gradle 会解析对应的开发依赖；GTCEu 使用与专用服务端兼容的固定版本。`ae2lt_version` 可通过 Gradle 属性覆盖，默认版本为 `2.1.4-beta3`。

`all` 档位还要求将以下对应版本的原始 JAR 放入 `build/applied-test-dependencies/`：

```text
appbot-1.6.0-alpha.3.jar
arseng-2.1.1-beta.jar
botania-neoforge-1.21.1-454-20260621.181850-47.jar
ars-nouveau-401955-8152094.jar
applied-pneumatics-1355087-8812885.jar
pneumaticcraft-repressurized-281849-8519226.jar
```

这些 JAR 不属于项目源码，不会随 Git 提交。请从对应模组的官方发布渠道获取。运行结束后检查日志中的测试总数和失败项。

在一次 `none` 档位运行中，满仓供应器轮询用例出现清空一台机器后未能在下一次尝试中发出全部 32 份的失败。该用例保留原有断言，原因仍待进一步确认。
