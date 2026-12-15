# NeoForge 1.21.1 的 #176 游戏测试

从工作树根目录运行以下命令。Gradle 从 Curse Maven 解析开发运行时使用的 Mystical Agriculture 8.0.26 和 Cucumber 8.0.16。准备任务会下载缺少的 MATC 1.7.1，按 Modrinth 公布的 SHA-1 校验后复制到专用服务端的 `mods` 目录。

```powershell
.\gradlew.bat -Pissue176GameTest -Puse_Xei=none --no-configuration-cache runGameTestServer
```

仅准备 MATC 时，可将任务名改为 `prepareIssue176TestMods`。默认安装包目录为 `build/issue176-mods`，可用 `-Pissue176ModsDir=路径` 指定其他目录。已有 MATC 安装包及 Mystical Agriculture、Cucumber 的 Gradle 依赖缓存时可加 `--offline`。缺包或哈希不符时，任务会报告目标路径、文件名和官方发行包下载地址。

`WornToolGameTests` 用已安装的 `matc:prudentium_essence` 配方编码样板，并使用 AE2 取料、终极矩阵分派和 ME 存储元件验证水晶磨损与返还。两份测试配方以 `neoforge:components` 约束伤害值，覆盖同一样板上的两个查询次序、重复工具槽及拒单后的计数。

单独运行这组用例时，给上述命令加 `-Pissue176WornToolsOnly`。独立实例写入 `build/issue176-worn-gametest/logs/latest.log`，完整测试实例写入 `build/issue176-gametest/logs/latest.log`。

MATC 1.7.1 会禁用神秘农业原有的初级精华配方，并清空其注魔水晶标签。测试配方在独立命名空间显式列出原标签的两种水晶，使用普通注魔水晶验证耗材、损毁和耐久附魔。窄配方覆盖九宫格裁剪后的工具返还，多产物配方覆盖跨堆叠产物的存档恢复和拆除。矩阵容量用例在同一核心同时运行普通任务与两笔工具批，检查占用、拒单、槽位释放以及结构重组后的待交付记录。

完整套件会搭建连接 AE2 合成 CPU 或 AdvancedAE 量子电脑的超级装配矩阵。MATC 网络使用一颗已有 7 点磨损的水晶完成 12 份精华，并核对最终磨损为 19。普通水晶网络检查十份订单的实际批次、64x 协处理器上 80 份分为 65 与 15，以及单混合核心上 530 份分为 512 与 18。混合任务用例在两种 CPU 上验证同一轮中的普通样板和工具样板共用派发额度。

## 工程锤与第三方合成 CPU

以下命令使用 NeoForge 21.1.238、AE2 19.2.17 和沉浸工程 12.4.2-194，分别测试 AdvancedAE 1.6.12 量子电脑、NeoECO 21.3.0 的 L4 计算系统，以及 AE2LT 2.1.4-beta3 与 Thunderbolt 2.0.3 的时轮 CPU。

```powershell
.\gradlew.bat -Pissue176GameTest -Pissue176ToolCpu=aae -Puse_Xei=none --no-configuration-cache runGameTestServer
.\gradlew.bat -Pissue176GameTest -Pissue176ToolCpu=neoeco -Puse_Xei=none --no-configuration-cache runGameTestServer
.\gradlew.bat -Pissue176GameTest -Pissue176ToolCpu=ae2lt -Puse_Xei=none --no-configuration-cache runGameTestServer
```

每个用例开启样板替代，库存中放入一把已磨损的工程锤和十二个铁锭，再订购十块铁板。用例核对实际执行订单的 CPU、产物数量、铁锭余量和矩阵峰值并行数，并分别验证工程锤磨损后返还和恰好用尽最后一点耐久。AE2LT 另有两项对照用例，直接使用 AE2 原有规划器生成计划后提交到同一个时轮 CPU 池。

AE2LT 测试实例排除项目当前的 AdvancedAE 和 NeoECO 开发依赖，以满足 AE2LT 声明的模组版本约束。各实例的 XML 报告分别写入 `build/standard-tool-aae`、`build/standard-tool-neoeco` 和 `build/standard-tool-ae2lt` 下的 `standard-tool-results.xml`。必需用例失败时，服务端返回非零退出码。

AE2LT 档位中，两项使用默认规划器的用例目前因无法生成工程锤配方计划而失败；使用原版 AE2 规划器的两项对照用例通过。失败原因尚未确认。
