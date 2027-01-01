# Changelog

## [Unreleased] / 未发布

### 中文

#### 新增
- 智能翻倍新增自动模式，按机器可用物品槽及流体罐容量批量发配，并支持 Mekanism 化学品及多种 Applied 附属资源。（by [@C-H716](https://github.com/C-H716) in [66e02c2a](https://github.com/GaLicn/ExtendedAE_Plus/commit/66e02c2a)、[5078fb98](https://github.com/GaLicn/ExtendedAE_Plus/commit/5078fb98)、[4c5ba0b2](https://github.com/GaLicn/ExtendedAE_Plus/commit/4c5ba0b2)）
- 供应器按钮新增新版与旧版智能翻倍发配模式切换。（by [@C-H716](https://github.com/C-H716) in [3ca05ba8](https://github.com/GaLicn/ExtendedAE_Plus/commit/3ca05ba8)）
- 智能翻倍新增开关，允许输入与输出包含相同资源的样板参与按 CPU 可用库存进行的批量派发。例如：输入 3000 mB 锰硫酸溶液和 4 个粗钛，输出 4 个钛热锭和 2500 mB 锰硫酸溶液，每份净消耗 500 mB 锰硫酸溶液（[#186](https://github.com/GaLicn/ExtendedAE_Plus/issues/186)）。（by [@C-H716](https://github.com/C-H716) in [77058f6b](https://github.com/GaLicn/ExtendedAE_Plus/commit/77058f6b)、[68a3d243](https://github.com/GaLicn/ExtendedAE_Plus/commit/68a3d243)、[a3cae571](https://github.com/GaLicn/ExtendedAE_Plus/commit/a3cae571)）
- 内存卡支持框选区域，并将卡中保存的配置批量应用到区域内机器（[#189](https://github.com/GaLicn/ExtendedAE_Plus/issues/189)）。（by [@C-H716](https://github.com/C-H716) in [a0cc140b](https://github.com/GaLicn/ExtendedAE_Plus/commit/a0cc140b)）
- 样板终端搜索新增按物品所属模组 ID 匹配样板，并支持合并空槽位显示。（by [@C-H716](https://github.com/C-H716) in [b59ae1a3](https://github.com/GaLicn/ExtendedAE_Plus/commit/b59ae1a3)）
- ME 终端支持冻结物品排序，同时继续实时更新库存数量。（by [@C-H716](https://github.com/C-H716) in [c3270021](https://github.com/GaLicn/ExtendedAE_Plus/commit/c3270021)）
- JEI 支持从 ME 网络提取流体桶（[#193](https://github.com/GaLicn/ExtendedAE_Plus/issues/193)）。（by [@C-H716](https://github.com/C-H716) in [84b5fd48](https://github.com/GaLicn/ExtendedAE_Plus/commit/84b5fd48)）
- 超级装配矩阵可按 CPU 与矩阵可用并行数批量合成耐久工具配方。（by [@C-H716](https://github.com/C-H716) in [3bb66cd3](https://github.com/GaLicn/ExtendedAE_Plus/commit/3bb66cd3)）
- 开放吞噬盘 `BigInteger` 插入 API，供第三方模组向吞噬盘写入大整数数量。（by [@C-H716](https://github.com/C-H716) in [5c0fd393](https://github.com/GaLicn/ExtendedAE_Plus/commit/5c0fd393)）
- 为吞噬盘与吞噬核心的物品描述添加动态文本效果。（by [@C-H716](https://github.com/C-H716) in [fa30d5b2](https://github.com/GaLicn/ExtendedAE_Plus/commit/fa30d5b2)、[194d8ccd](https://github.com/GaLicn/ExtendedAE_Plus/commit/194d8ccd)）
- 添加玩偶互动。（by [@C-H716](https://github.com/C-H716) in [690c2de1](https://github.com/GaLicn/ExtendedAE_Plus/commit/690c2de1)）
- 新增“吞噬核心”与“吞噬万籁的寂静”挑战成就，分别通过获得吞噬核心与吞噬盘触发。（by [@C-H716](https://github.com/C-H716) in [23d910f4](https://github.com/GaLicn/ExtendedAE_Plus/commit/23d910f4)）
- 开放自动智能翻倍 CPU 批次派发 API（版本 1），供第三方合成 CPU 查询可接单份数、提交完整批次并恢复基础样板次数，同时提供接入文档与 GameTest。（by [@C-H716](https://github.com/C-H716) in [ff368070](https://github.com/GaLicn/ExtendedAE_Plus/commit/ff368070)）

#### 变更
- 为智能阻挡和智能翻倍按钮添加状态专用图标。（by [@C-H716](https://github.com/C-H716) in [cc4b536a](https://github.com/GaLicn/ExtendedAE_Plus/commit/cc4b536a)、[0c7550cb](https://github.com/GaLicn/ExtendedAE_Plus/commit/0c7550cb)）
- 修正镜像样板绑定器的范围绑定提示，明确按住 Shift 并依次右键两个镜像样板供应器设置范围。（by [@C-H716](https://github.com/C-H716) in [8ed14edf](https://github.com/GaLicn/ExtendedAE_Plus/commit/8ed14edf)）
- 样板供应器状态控制器新增“切换自动／手动”按钮，互换已开启供应器的自动与手动智能翻倍模式，已关闭的供应器保持关闭；旧存档中已开启智能翻倍的供应器默认迁移为手动模式。（by [@C-H716](https://github.com/C-H716) in [66f5d1cf](https://github.com/GaLicn/ExtendedAE_Plus/commit/66f5d1cf)、[3099649a](https://github.com/GaLicn/ExtendedAE_Plus/commit/3099649a)）
- 上传界面恢复唯一匹配自动上传开关按钮，并同步更新配置项与提示文本。（by [@GaLicn](https://github.com/GaLicn) in [9fa3bc12](https://github.com/GaLicn/ExtendedAE_Plus/commit/9fa3bc12)）
- 移除 Ctrl+Q 快捷样板创建功能；旧存档中尚未完成上传的待处理样板会在玩家登录时返还至背包。（by [@GaLicn](https://github.com/GaLicn) in [4c20df70](https://github.com/GaLicn/ExtendedAE_Plus/commit/4c20df70)）

#### 修复
- 补注册超级水晶装配器和超级电路切片机的 AE 内存卡机器代表物品。（by [@C-H716](https://github.com/C-H716) in [0faf6ab0](https://github.com/GaLicn/ExtendedAE_Plus/commit/0faf6ab0)）
- 修复超级电路切片器无法响应 AE 内存卡配置读写操作的问题。（by [@C-H716](https://github.com/C-H716) in [b8728e61](https://github.com/GaLicn/ExtendedAE_Plus/commit/b8728e61)）
- 修复吞噬盘网络库存刷新、模糊物品变体合并、混合写入溢出与重复挂载计数问题，并增强存档数据保护（[#191](https://github.com/GaLicn/ExtendedAE_Plus/issues/191)）。（by [@C-H716](https://github.com/C-H716) in [37074d8b](https://github.com/GaLicn/ExtendedAE_Plus/commit/37074d8b)、[dd39450e](https://github.com/GaLicn/ExtendedAE_Plus/commit/dd39450e)、[3bd1a2de](https://github.com/GaLicn/ExtendedAE_Plus/commit/3bd1a2de)、[5508110a](https://github.com/GaLicn/ExtendedAE_Plus/commit/5508110a)、[2266339e](https://github.com/GaLicn/ExtendedAE_Plus/commit/2266339e)）
- 补全 JEI / EMI 中的快捷搜索和收藏物品库存显示，并修复不同物品数据被合并为同一库存条目的问题。（by [@C-H716](https://github.com/C-H716) in [c6355ca0](https://github.com/GaLicn/ExtendedAE_Plus/commit/c6355ca0)、[958b1314](https://github.com/GaLicn/ExtendedAE_Plus/commit/958b1314)）
- 修复样板上传撤回时的目标定位，并校验原样板，避免撤回错误条目。（by [@C-H716](https://github.com/C-H716) in [d3f2355e](https://github.com/GaLicn/ExtendedAE_Plus/commit/d3f2355e)、[0110f008](https://github.com/GaLicn/ExtendedAE_Plus/commit/0110f008)）
- 修复超级装配矩阵批量合成时未能复用仅耐久度不同的合成工具的问题（[#176](https://github.com/GaLicn/ExtendedAE_Plus/issues/176)）。（by [@C-H716](https://github.com/C-H716) in [466e558c](https://github.com/GaLicn/ExtendedAE_Plus/commit/466e558c)）
- 修复供应器倍率按钮首次打开时跳位、上限输入框错位及片状供应器名称提示异常。（by [@C-H716](https://github.com/C-H716) in [798d2ffd](https://github.com/GaLicn/ExtendedAE_Plus/commit/798d2ffd)、[712b5433](https://github.com/GaLicn/ExtendedAE_Plus/commit/712b5433)、[17dbf92b](https://github.com/GaLicn/ExtendedAE_Plus/commit/17dbf92b)）
- 修复合成样板唯一供应器误匹配与上传尝试顺序问题：上传合成样板时按配置优先级尝试装配矩阵与 ECO，均未接收时回退到唯一匹配且可执行合成计划的供应器（[#198](https://github.com/GaLicn/ExtendedAE_Plus/issues/198)）。（by [@C-H716](https://github.com/C-H716) in [78643041](https://github.com/GaLicn/ExtendedAE_Plus/commit/78643041)、[de7fd8ca](https://github.com/GaLicn/ExtendedAE_Plus/commit/de7fd8ca)）
- 修复超级装配矩阵在区块卸载后重算时重新加载已卸载区块、导致区块反复重载与内存持续增长的问题，并修复蓝图归属与邻区加载（[#199](https://github.com/GaLicn/ExtendedAE_Plus/issues/199)）。（by [@C-H716](https://github.com/C-H716) in [83434dfe](https://github.com/GaLicn/ExtendedAE_Plus/commit/83434dfe)、[0d3ea437](https://github.com/GaLicn/ExtendedAE_Plus/commit/0d3ea437)、[02eef9a0](https://github.com/GaLicn/ExtendedAE_Plus/commit/02eef9a0)）
- 修复无线收发器与标签无线网络在区块卸载重载、拓扑变更后无法自动重连的问题，并修复频道卡在实体与无线连接间切换（[#200](https://github.com/GaLicn/ExtendedAE_Plus/issues/200)）。（by [@C-H716](https://github.com/C-H716) in [2d891e17](https://github.com/GaLicn/ExtendedAE_Plus/commit/2d891e17)、[9407a431](https://github.com/GaLicn/ExtendedAE_Plus/commit/9407a431)、[b9d40ba7](https://github.com/GaLicn/ExtendedAE_Plus/commit/b9d40ba7)）
- 修复升级槽兼容逻辑会向未注册频道卡的第三方机器添加升级槽的问题，并保留供应器缩容前的升级卡（[#206](https://github.com/GaLicn/ExtendedAE_Plus/issues/206)）。（by [@C-H716](https://github.com/C-H716) in [3a711dde](https://github.com/GaLicn/ExtendedAE_Plus/commit/3a711dde)、[751b396b](https://github.com/GaLicn/ExtendedAE_Plus/commit/751b396b)、[95c23422](https://github.com/GaLicn/ExtendedAE_Plus/commit/95c23422)）
- 修复 NeoECOAE 样板上传与样板磁盘上传的兼容问题，兼容旧版上传接口并保护结果待确认的样板（[#207](https://github.com/GaLicn/ExtendedAE_Plus/issues/207)）。（by [@C-H716](https://github.com/C-H716) in [d2dc4997](https://github.com/GaLicn/ExtendedAE_Plus/commit/d2dc4997)、[dfd48550](https://github.com/GaLicn/ExtendedAE_Plus/commit/dfd48550)）
- 修复镜像样板供应器未同步主供应器智能阻挡状态的问题。（by [@Heartlesx](https://github.com/Heartlesx) in [b93836d2](https://github.com/GaLicn/ExtendedAE_Plus/commit/b93836d2)）
- 修复 JEI 中由 ME 发信器（合成卡）提供的物品无法中键下单的问题，并将中键下单的回退搜索词改由客户端翻译（[#201](https://github.com/GaLicn/ExtendedAE_Plus/pull/201)）。（by [@moerderin](https://github.com/moerderin) in [5c158fb7](https://github.com/GaLicn/ExtendedAE_Plus/commit/5c158fb7)）
- 修复无线收发器拆除或解除锁定时与 FireCore 组合导致服务端崩溃的问题（[#196](https://github.com/GaLicn/ExtendedAE_Plus/issues/196)）。（by [@GaLicn](https://github.com/GaLicn) in [d8a6b059](https://github.com/GaLicn/ExtendedAE_Plus/commit/d8a6b059)）

### English

#### Added
- Added an automatic Smart Doubling mode that batches according to available machine item slots and fluid tank capacity, with support for Mekanism chemicals and several Applied add-on resources.（by [@C-H716](https://github.com/C-H716) in [66e02c2a](https://github.com/GaLicn/ExtendedAE_Plus/commit/66e02c2a)、[5078fb98](https://github.com/GaLicn/ExtendedAE_Plus/commit/5078fb98)、[4c5ba0b2](https://github.com/GaLicn/ExtendedAE_Plus/commit/4c5ba0b2)）
- Provider buttons can now switch between the new and legacy Smart Doubling dispatch modes.（by [@C-H716](https://github.com/C-H716) in [3ca05ba8](https://github.com/GaLicn/ExtendedAE_Plus/commit/3ca05ba8)）
- Added a Smart Doubling option for batch-dispatching patterns that use the same resource as both input and output, based on available CPU inventory. For example, a recipe can consume 3000 mB manganese sulfuric solution and 4 raw titanium, produce 4 titanium hot ingots and return 2500 mB manganese sulfuric solution, for a net consumption of 500 mB solution per craft ([#186](https://github.com/GaLicn/ExtendedAE_Plus/issues/186)).（by [@C-H716](https://github.com/C-H716) in [77058f6b](https://github.com/GaLicn/ExtendedAE_Plus/commit/77058f6b)、[68a3d243](https://github.com/GaLicn/ExtendedAE_Plus/commit/68a3d243)、[a3cae571](https://github.com/GaLicn/ExtendedAE_Plus/commit/a3cae571)）
- Memory Cards can apply saved settings to multiple machines within a selected area ([#189](https://github.com/GaLicn/ExtendedAE_Plus/issues/189)).（by [@C-H716](https://github.com/C-H716) in [a0cc140b](https://github.com/GaLicn/ExtendedAE_Plus/commit/a0cc140b)）
- Pattern Terminal search can now match patterns by item mod ID, and empty slots can be merged.（by [@C-H716](https://github.com/C-H716) in [b59ae1a3](https://github.com/GaLicn/ExtendedAE_Plus/commit/b59ae1a3)）
- ME Terminals can freeze item sorting while continuing to update stock quantities live.（by [@C-H716](https://github.com/C-H716) in [c3270021](https://github.com/GaLicn/ExtendedAE_Plus/commit/c3270021)）
- JEI now supports pulling fluid buckets from the ME network ([#193](https://github.com/GaLicn/ExtendedAE_Plus/issues/193)).（by [@C-H716](https://github.com/C-H716) in [84b5fd48](https://github.com/GaLicn/ExtendedAE_Plus/commit/84b5fd48)）
- The Super Assembler Matrix can batch-craft durability-based tool recipes according to available CPU and matrix parallelism.（by [@C-H716](https://github.com/C-H716) in [3bb66cd3](https://github.com/GaLicn/ExtendedAE_Plus/commit/3bb66cd3)）
- Exposed a `BigInteger` insertion API for third-party mods to write large quantities into Devourer Cells.（by [@C-H716](https://github.com/C-H716) in [5c0fd393](https://github.com/GaLicn/ExtendedAE_Plus/commit/5c0fd393)）
- Added animated text to the Devourer Cell and Devouring Core item descriptions.（by [@C-H716](https://github.com/C-H716) in [fa30d5b2](https://github.com/GaLicn/ExtendedAE_Plus/commit/fa30d5b2)、[194d8ccd](https://github.com/GaLicn/ExtendedAE_Plus/commit/194d8ccd)）
- Add doll interaction.（by [@C-H716](https://github.com/C-H716) in [690c2de1](https://github.com/GaLicn/ExtendedAE_Plus/commit/690c2de1)）
- Added the "Devouring Core" and "Devourer of Cosmic Silence" challenge advancements, triggered by obtaining the Devouring Core and the Devourer Cell respectively.（by [@C-H716](https://github.com/C-H716) in [23d910f4](https://github.com/GaLicn/ExtendedAE_Plus/commit/23d910f4)）
- Exposed the automatic Smart Doubling CPU batch dispatch API (version 1) for third-party crafting CPUs to quote batch capacity, submit complete batches, and restore base pattern counts, with integration documentation and GameTests.（by [@C-H716](https://github.com/C-H716) in [ff368070](https://github.com/GaLicn/ExtendedAE_Plus/commit/ff368070)）

#### Changed
- Added state-specific icons to the Smart Blocking and Smart Doubling buttons.（by [@C-H716](https://github.com/C-H716) in [cc4b536a](https://github.com/GaLicn/ExtendedAE_Plus/commit/cc4b536a)、[0c7550cb](https://github.com/GaLicn/ExtendedAE_Plus/commit/0c7550cb)）
- Clarified the Mirror Pattern Binder range-binding instructions: hold Shift and right-click two mirror providers to set the range.（by [@C-H716](https://github.com/C-H716) in [8ed14edf](https://github.com/GaLicn/ExtendedAE_Plus/commit/8ed14edf)）
- Added a Toggle Auto / Manual button to the Pattern Provider Status Controller that swaps Auto and Manual Smart Doubling modes for enabled providers while leaving disabled providers off; enabled providers in legacy saves now migrate to Manual mode.（by [@C-H716](https://github.com/C-H716) in [66f5d1cf](https://github.com/GaLicn/ExtendedAE_Plus/commit/66f5d1cf)、[3099649a](https://github.com/GaLicn/ExtendedAE_Plus/commit/3099649a)）
- Restored the unique-match auto-upload toggle button in the upload screen and updated its config option and tooltip text.（by [@GaLicn](https://github.com/GaLicn) in [9fa3bc12](https://github.com/GaLicn/ExtendedAE_Plus/commit/9fa3bc12)）
- Removed the Ctrl+Q quick pattern creation feature; patterns still pending upload in legacy saves are returned to the player's inventory on login.（by [@GaLicn](https://github.com/GaLicn) in [4c20df70](https://github.com/GaLicn/ExtendedAE_Plus/commit/4c20df70)）

#### Fixed
- Registered the Super Crystal Assembler and Super Circuit Cutter as representative items for AE Memory Cards.（by [@C-H716](https://github.com/C-H716) in [0faf6ab0](https://github.com/GaLicn/ExtendedAE_Plus/commit/0faf6ab0)）
- Fixed the Super Circuit Cutter failing to respond to AE Memory Card read/write interactions.（by [@C-H716](https://github.com/C-H716) in [b8728e61](https://github.com/GaLicn/ExtendedAE_Plus/commit/b8728e61)）
- Fixed stale Devourer Cell network listings, fuzzy item variant aggregation, mixed-insert overflow, and duplicate-mount accounting, with stronger save-data protection ([#191](https://github.com/GaLicn/ExtendedAE_Plus/issues/191)).（by [@C-H716](https://github.com/C-H716) in [37074d8b](https://github.com/GaLicn/ExtendedAE_Plus/commit/37074d8b)、[dd39450e](https://github.com/GaLicn/ExtendedAE_Plus/commit/dd39450e)、[3bd1a2de](https://github.com/GaLicn/ExtendedAE_Plus/commit/3bd1a2de)、[5508110a](https://github.com/GaLicn/ExtendedAE_Plus/commit/5508110a)、[2266339e](https://github.com/GaLicn/ExtendedAE_Plus/commit/2266339e)）
- Restored quick search and stock display for favorites in JEI / EMI, and fixed distinct item data variants being treated as the same stock entry.（by [@C-H716](https://github.com/C-H716) in [c6355ca0](https://github.com/GaLicn/ExtendedAE_Plus/commit/c6355ca0)、[958b1314](https://github.com/GaLicn/ExtendedAE_Plus/commit/958b1314)）
- Fixed pattern-upload undo targeting and validated the original pattern to prevent removing the wrong entry.（by [@C-H716](https://github.com/C-H716) in [d3f2355e](https://github.com/GaLicn/ExtendedAE_Plus/commit/d3f2355e)、[0110f008](https://github.com/GaLicn/ExtendedAE_Plus/commit/0110f008)）
- Fixed the Super Assembler Matrix failing to reuse crafting tools that differ only in durability during batch crafting ([#176](https://github.com/GaLicn/ExtendedAE_Plus/issues/176)).（by [@C-H716](https://github.com/C-H716) in [466e558c](https://github.com/GaLicn/ExtendedAE_Plus/commit/466e558c)）
- Fixed the provider scaling button shifting on first open, a misplaced limit input field, and incorrect name hints for Pattern Provider Parts.（by [@C-H716](https://github.com/C-H716) in [798d2ffd](https://github.com/GaLicn/ExtendedAE_Plus/commit/798d2ffd)、[712b5433](https://github.com/GaLicn/ExtendedAE_Plus/commit/712b5433)、[17dbf92b](https://github.com/GaLicn/ExtendedAE_Plus/commit/17dbf92b)）
- Fixed crafting pattern unique-provider mismatch and upload attempt order: crafting patterns now try the Assembler Matrix and ECO in configured priority order, falling back to the unique matching provider that can accept crafting plans ([#198](https://github.com/GaLicn/ExtendedAE_Plus/issues/198)).（by [@C-H716](https://github.com/C-H716) in [78643041](https://github.com/GaLicn/ExtendedAE_Plus/commit/78643041)、[de7fd8ca](https://github.com/GaLicn/ExtendedAE_Plus/commit/de7fd8ca)）
- Fixed Super Assembler Matrix recalculation loading unloaded chunks, which caused repeated chunk reloads and unbounded memory growth, and fixed blueprint ownership and neighbor-chunk loading ([#199](https://github.com/GaLicn/ExtendedAE_Plus/issues/199)).（by [@C-H716](https://github.com/C-H716) in [83434dfe](https://github.com/GaLicn/ExtendedAE_Plus/commit/83434dfe)、[0d3ea437](https://github.com/GaLicn/ExtendedAE_Plus/commit/0d3ea437)、[02eef9a0](https://github.com/GaLicn/ExtendedAE_Plus/commit/02eef9a0)）
- Fixed Wireless Transceivers and labeled wireless networks failing to reconnect after chunk unloads or topology changes, and fixed Channel Cards switching between physical and wireless connections ([#200](https://github.com/GaLicn/ExtendedAE_Plus/issues/200)).（by [@C-H716](https://github.com/C-H716) in [2d891e17](https://github.com/GaLicn/ExtendedAE_Plus/commit/2d891e17)、[9407a431](https://github.com/GaLicn/ExtendedAE_Plus/commit/9407a431)、[b9d40ba7](https://github.com/GaLicn/ExtendedAE_Plus/commit/b9d40ba7)）
- Fixed upgrade-slot compatibility adding slots to third-party machines that do not register Channel Cards, and preserved upgrade cards before provider slot shrinkage ([#206](https://github.com/GaLicn/ExtendedAE_Plus/issues/206)).（by [@C-H716](https://github.com/C-H716) in [3a711dde](https://github.com/GaLicn/ExtendedAE_Plus/commit/3a711dde)、[751b396b](https://github.com/GaLicn/ExtendedAE_Plus/commit/751b396b)、[95c23422](https://github.com/GaLicn/ExtendedAE_Plus/commit/95c23422)）
- Fixed NeoECOAE pattern upload and pattern-disk upload compatibility, supporting legacy upload interfaces and protecting patterns whose upload result is pending confirmation ([#207](https://github.com/GaLicn/ExtendedAE_Plus/issues/207)).（by [@C-H716](https://github.com/C-H716) in [d2dc4997](https://github.com/GaLicn/ExtendedAE_Plus/commit/d2dc4997)、[dfd48550](https://github.com/GaLicn/ExtendedAE_Plus/commit/dfd48550)）
- Fixed the Mirror Pattern Provider not syncing the master provider's smart blocking state.（by [@Heartlesx](https://github.com/Heartlesx) in [b93836d2](https://github.com/GaLicn/ExtendedAE_Plus/commit/b93836d2)）
- Fixed JEI middle-click ordering for items provided by ME level emitters (with a Crafting Card) and moved fallback search text translation to the client ([#201](https://github.com/GaLicn/ExtendedAE_Plus/pull/201)).（by [@moerderin](https://github.com/moerderin) in [5c158fb7](https://github.com/GaLicn/ExtendedAE_Plus/commit/5c158fb7)）
- Fixed a server crash when removing or unlocking Wireless Transceivers in combination with FireCore ([#196](https://github.com/GaLicn/ExtendedAE_Plus/issues/196)).（by [@GaLicn](https://github.com/GaLicn) in [d8a6b059](https://github.com/GaLicn/ExtendedAE_Plus/commit/d8a6b059)）

## [1.6.4.2]

### Changed / 变更
- 将 JEI 最低版本要求调整为 19.64.0.455
  - Raised the minimum required JEI version to 19.64.0.455

## [1.6.0-f1]

### Changed / 变更
- 修改NeoEco模组可选依赖的加载时序为NONE
  - Modify the loading timing of the optional dependencies of the NeoEco module to NONE


  
## [1.6.4]

### Added / 新增
- Jade 提示框新增 AE2 网络库存显示
  - Added AE2 network stock display to Jade tooltips.
- EMI 物品列表新增 AE2 网络库存叠加显示与开关按钮
  - Added AE2 network stock overlays and a toggle button to the EMI ingredient list.
- 新增世界方块强制下单功能，可通过 Shift+鼠标中键对准方块发起合成请求
  - Added forced crafting requests for targeted world blocks with Shift+middle-click.
- 新增 NeoECOAE 样板上传支持，可配置优先上传至装配矩阵或 ECO，优先目标拒绝时自动尝试另一目标
  - Added NeoECOAE pattern upload support with configurable Matrix/ECO priority and fallback when the preferred target rejects the upload.
- 样板上传新增目标供应器重复检测，忽略编码作者差异，避免重复上传并回收重复样板
  - Added duplicate pattern detection for target providers, ignoring encoder differences and returning duplicate patterns instead of uploading them.

### Changed / 变更
- 将 JEI 最低版本要求调整为 19.70.0.460
  - Raised the minimum required JEI version to 19.70.0.460.
- 更新能源核心、量子核心、存储核心、空间核心与吞噬核心的贴图，并调整相关注册
  - Updated the textures of the Energy, Quantum, Storage, Spatial, and Devouring Cores, along with related registrations.
- 重构样板上传工具，拆分供应器上传、配方类型映射与装配矩阵上传职责，并清理未使用代码
  - Refactored pattern upload utilities into provider uploads, recipe-type mappings, and matrix uploads, removing unused code.
- 重构 AE2、ExtendedAE、AdvancedAE、JEI、拼音搜索与 FTB Teams 等兼容逻辑，以访问器、直接引用或兼容桥接替代运行时反射
  - Refactored compatibility with AE2, ExtendedAE, AdvancedAE, JEI, pinyin search, and FTB Teams to replace runtime reflection with accessors, direct references, or compatibility bridges.
- 全局翻倍限制保存失败时不再吞掉异常
  - Failures when saving global multiplier limits are no longer silently suppressed.

### Fixed / 修复
- 修复 JEI / EMI 中 Mekanism 化学品无法通过鼠标中键下单的问题，并补齐 JEI 化学品的 Shift+左键交互
  - Fixed middle-click crafting requests for Mekanism chemicals in JEI / EMI and restored Shift+left-click interactions for chemicals in JEI.
- 修复 EMI 流体数量换算错误，并改用 AE2 官方转换器处理化学品
  - Fixed incorrect fluid quantity conversion in EMI and switched chemical handling to AE2's official converters.
- 修复物品数据组件存在差异时，JEI / EMI 可合成标记缺失及中键下单无响应的问题
  - Fixed missing craftability indicators and unresponsive middle-click crafting requests in JEI / EMI when item data components differ.
- 修复 TMRV 环境下误访问 JEI 实现类的兼容问题，并统一可选模组检测逻辑
  - Fixed compatibility issues caused by accessing JEI implementation classes under TMRV and unified optional-mod detection.
- 修复 JEI 书签栏按钮的点击处理，以及 EMI 按钮未绘制时仍拦截点击的问题
  - Fixed click handling for JEI bookmark buttons and EMI buttons intercepting clicks while not rendered.
- 修复 EMI 中 Ctrl+Q 错误作用于背包槽位物品的问题
  - Fixed Ctrl+Q incorrectly affecting inventory-slot items in EMI.
- 修复唯一直传可能将样板上传到错误供应器的问题，并清理命中后的搜索词，避免后续样板误传
  - Fixed automatic uploads with a unique match targeting the wrong provider and cleared the search after a match to prevent subsequent misdirected uploads.
- 修复通过超级装配矩阵上传的合成样板无法正确撤回的问题
  - Fixed undo support for crafting patterns uploaded through the Super Assembler Matrix.
- 修复配方类型路径同名时映射到错误供应器的问题，发生冲突时使用包含命名空间的完整 ID，并在映射列表中标记冲突
  - Fixed recipe types with identical paths mapping to the wrong providers; conflicts now use full namespaced IDs and are marked in the mapping list.
- 修复重新进入世界后虚拟合成卡失效的问题，并完善 ECO 与虚拟合成卡的兼容
  - Fixed Virtual Crafting Cards becoming inactive after rejoining a world and improved their compatibility with ECO.
- 修复超级装配矩阵合成任务读档后丢失供应器与智能倍增倍率的问题，兼容 AE2 与 AdvancedAE 合成任务
  - Fixed Super Assembler Matrix crafting jobs losing providers and smart-scaling multipliers after loading, including AE2 and AdvancedAE jobs.
- 修复带返还物或输出即输入的样板参与批量发配时可能卡死的问题
  - Fixed crafting stalls caused by batch dispatching patterns with returned ingredients or outputs that also serve as inputs.
- 修复超级矩阵样板能量注入在其他模组覆盖合成执行方法时引发的 VerifyError 崩溃
  - Fixed a VerifyError crash in Super Matrix pattern energy injection when another mod overwrites the crafting execution method.
- 修复频道卡切换维度时泄漏客户端世界的问题，并修正辅助方法的 Mixin 隔离声明
  - Fixed Channel Cards retaining client worlds after dimension changes and corrected Mixin isolation for helper methods.
- 补齐 JEI 网络库存叠加配置、ECO 上传配置的翻译与 ECO 上传成功提示
  - Added missing translations for JEI network stock overlay settings, ECO upload settings, and ECO upload success messages.

### Removed / 移除
- 移除实体加速器及其加速卡的全部功能
  - Removed all Entity Accelerator and Entity Acceleration Card functionality.
- 移除 AE2CS 自装配式供应器基于类名识别的矩阵直传适配
  - Removed class-name-based direct matrix upload compatibility for AE2CS self-assembling providers.

## [1.6.3]

### Added / 新增
- 开放样板上传 API，方便第三方集成上传功能
  - Exposed the pattern upload API to simplify third-party integration.
- 超级机器系列支持配置输出面
  - Added configurable output sides for the Super Machine series.

### Changed / 变更
- JEI 书签栏任意位置均可通过鼠标中键触发下单
  - Middle-click ordering can now be triggered from anywhere in the JEI bookmark list.
- JEI 中的可合成标记由 `craft` 改为 `+`
  - Changed the craftable indicator in JEI from `craft` to `+`.
- 更新 iava 玩偶皮肤
  - Updated the iava doll skin.
- 将 JEI 最低版本要求调整为 19.56.0
  - Raised the minimum required JEI version to 19.56.0.
- 移除获取映射名称时对 GregTech 的特殊处理
  - Removed GregTech-specific handling when retrieving mapping names.

### Fixed / 修复
- 修复镜像样板供应器的智能阻挡不生效的问题
  - Fixed smart blocking not working for the Mirror Pattern Provider.
- 修正“无瑕的莱卓罗水晶母岩”的命名文本
  - Corrected the display name of Flawless Lattra Budding Crystal.
- 修复频道卡右键交互异常
  - Fixed the Channel Card right-click interaction.
- 修复 JEI 中流体与化学品不显示的问题
  - Fixed fluids and chemicals not appearing in JEI.

### Performance / 性能
- 优化“吞噬万籁的寂静”的性能
  - Optimized the performance of Devouring Silence.

## [1.6.2]

### Added / 新增
- JEI 与 AE2 的相关联动操作现支持 EMI
  - JEI and AE2 integration features now support EMI.
- 补充莱卓罗水晶系列标签
  - Added tags for the Lattra Crystal series.
- 为吞噬盘添加在驱动器中的显示模型
  - Added an in-drive display model for the Annihilation Plane.

### Changed / 变更
- 超级水晶装配器与超级电路切片机的配方现与原版机器配方同步
  - Super Crystal Assembler and Super Circuit Cutter recipes now stay synchronized with their original machine recipes.
- 调整扩展样板供应器的 UI 布局
  - Adjusted the Extended Pattern Provider UI layout.
- 修改终极超级装配矩阵构建工具的贴图
  - Updated the texture of the Ultimate Super Assembler Matrix Builder.

### Fixed / 修复
- 修复超级装配矩阵样板倍增后，AE 电量缓存可能不足以完成发配的问题
  - Fixed AE energy cache potentially being insufficient to complete dispatching after multiplying Super Assembler Matrix patterns.
- 修复超级装配矩阵部件生命周期管理问题导致的崩溃
  - Fixed a crash caused by lifecycle management issues in Super Assembler Matrix components.
- 修复供应器高亮提示文本错误
  - Fixed incorrect highlight hint text for Pattern Providers.
- 修复 F 键搜索在部分区域无法获取的问题
  - Fixed F-key search being unable to retrieve results in certain areas.

## [1.6.1]

### Added / 新增
- JEI 书签栏新增 AE2 网络库存显示开关按钮，默认开启；关闭后停止扫描 JEI 槽位，并兼容 1.21 新旧版 JEI 界面结构
  - Added an enabled-by-default AE2 network inventory toggle to the JEI bookmark bar; disabling it stops JEI slot scanning, with compatibility for both legacy and modern JEI layouts on 1.21.

### Changed / 变更
- 优化普通与终极超级装配矩阵的样板输入匹配，避免合成过程中反复扫描大型矩阵结构
  - Optimized pattern input matching for regular and Ultimate Super Assembler Matrices to avoid repeatedly scanning large matrix structures during crafting.

### Fixed / 修复
- 修复部分使用优化渲染器的整合包中，超级装配矩阵框架完全透明或丢失连接纹理的问题
  - Fixed the Super Assembler Matrix Frame becoming fully invisible or losing connected textures in some modpacks with optimized renderers.
- 修复物品栏中存在未装入任何子终端的通用无线终端时，JEI 网络库存同步导致游戏崩溃的问题
  - Fixed a crash during JEI network inventory synchronization when an empty Universal Wireless Terminal was present in the player's inventory.
- 修复超级水晶装配器未正确暴露流体库存，导致外部设备无法输入配方流体的问题
  - Fixed the Super Crystal Assembler not exposing its fluid inventory correctly, which prevented external devices from inserting recipe fluids.
- 修复标签库存 ME 接口无法使用 AE2 扳手潜行右键拆除的问题
  - Fixed the Tag Inventory ME Interface not being dismantlable by shift-right-clicking with an AE2 wrench.
- 修复终极超级装配矩阵成型后四个上传核心仍显示设备离线的问题
  - Fixed the four Upload Cores in the Ultimate Super Assembler Matrix remaining offline after formation.
- 修复终极超级装配矩阵错误占用 313 个频道的问题，成型后整个结构现在仅占用一个频道
  - Fixed the Ultimate Super Assembler Matrix incorrectly consuming 313 channels; the formed structure now uses only one channel.

### Docs / 文档
- 为标签库存 ME 接口新增中英文 GuideME 页面，并支持通过物品上的 G 键跳转到对应说明
  - Added English and Chinese GuideME pages for the Tag Inventory ME Interface, including G-key navigation from the item.

## [1.6.1] Republish

### Added / 新增
- JEI 书签栏新增 AE2 网络库存显示开关按钮，默认开启；关闭后停止扫描 JEI 槽位，并兼容 1.21 新旧版 JEI 界面结构
  - Added an enabled-by-default AE2 network inventory toggle to the JEI bookmark bar; disabling it stops JEI slot scanning, with compatibility for both legacy and modern JEI layouts on 1.21.

### Changed / 变更
- 优化普通与终极超级装配矩阵的样板输入匹配，避免合成过程中反复扫描大型矩阵结构
  - Optimized pattern input matching for regular and Ultimate Super Assembler Matrices to avoid repeatedly scanning large matrix structures during crafting.

### Fixed / 修复
- 修复部分使用优化渲染器的整合包中，超级装配矩阵框架完全透明或丢失连接纹理的问题
  - Fixed the Super Assembler Matrix Frame becoming fully invisible or losing connected textures in some modpacks with optimized renderers.
- 修复物品栏中存在未装入任何子终端的通用无线终端时，JEI 网络库存同步导致游戏崩溃的问题
  - Fixed a crash during JEI network inventory synchronization when an empty Universal Wireless Terminal was present in the player's inventory.
- 修复超级水晶装配器未正确暴露流体库存，导致外部设备无法输入配方流体的问题
  - Fixed the Super Crystal Assembler not exposing its fluid inventory correctly, which prevented external devices from inserting recipe fluids.
- 修复标签库存 ME 接口无法使用 AE2 扳手潜行右键拆除的问题
  - Fixed the Tag Inventory ME Interface not being dismantlable by shift-right-clicking with an AE2 wrench.
- 修复终极超级装配矩阵成型后四个上传核心仍显示设备离线的问题
  - Fixed the four Upload Cores in the Ultimate Super Assembler Matrix remaining offline after formation.
- 修复终极超级装配矩阵错误占用 313 个频道的问题，成型后整个结构现在仅占用一个频道
  - Fixed the Ultimate Super Assembler Matrix incorrectly consuming 313 channels; the formed structure now uses only one channel.

### Docs / 文档
- 为标签库存 ME 接口新增中英文 GuideME 页面，并支持通过物品上的 G 键跳转到对应说明
  - Added English and Chinese GuideME pages for the Tag Inventory ME Interface, including G-key navigation from the item.

## [1.6.0-f2]

### Changed / 变更
- 超级装配矩阵支持通过存储总线输入编码样板
  - Super Assembler Matrix now supports inserting encoded patterns through Storage Buses.

### Fixed / 修复
- 修复库存 ME 接口无法输入大写字母或粘贴内容的问题
  - Fixed an issue where the Inventory ME Interface did not accept uppercase letters or pasted content.
- 修复原版装配矩阵使用矩阵玻璃时的异常问题
  - Fixed issues with the original Assembler Matrix when using Matrix Glass.

## [1.6.0-f1]

### Fixed / 修复
- 修复超级装配矩阵框架与墙壁无法使用镐子快速挖掘的问题
  - Fixed an issue where Super Assembler Matrix Frames and Walls could not be mined quickly with pickaxes.

## [1.6.0]

### Added / 新增
- 新增 Lattra（莱卓罗）水晶系列
  - Added the Lattra Crystal series.
- 新增超级水晶装配器与超级电路切片机
  - Added the Super Crystal Assembler and Super Circuit Cutter.
- 新增超级装配矩阵
  - Added the Super Assembler Matrix.
- 新增标签库存 ME 接口，支持通过标签表达式过滤网络库存
  - Added the Tag Inventory ME Interface with tag-expression filtering for network inventory.
- JEI 新增 AE2 网络物品存量与可合成状态显示
  - Added AE2 network stock and craftability indicators to JEI.
- 新增终极超级装配矩阵及其结构搭建器
  - Added the Ultimate Super Assembler Matrix and its structure builder.
- 新增伪装适用方块
  - Added the Disguise-Compatible Block.
- 样板供应器选择界面新增可视化配方类型映射管理
  - Added visual recipe-type mapping management to the Pattern Provider selection screen.

### Changed / 变更
- 移除扩展样板供应器槽位倍增配置，改为使用扩容卡增加可用页数
  - Removed the Extended Pattern Provider slot multiplier configuration; available pages are now increased with Expansion Cards.
- 重构样板上传的配方类型解析与映射流程，并支持 Oritech 配方类型
  - Refactored recipe-type parsing and mapping for pattern uploads, with support for Oritech recipe types.
- 重构通过无线终端物品获取 AE2 网络节点的实现
  - Refactored AE2 network node lookup through wireless terminal items.
- 将 `_feng` 玩偶的注册 ID 与相关变量名修改为 `_leng`
  - Renamed the `_feng` doll registration ID and related variable names to `_leng`.
- 镜像样板供应器现可绑定 AdvancedAE 高级样板供应器
  - Mirror Pattern Providers can now bind to AdvancedAE Advanced Pattern Providers.
- 频道卡现可用于 AdvancedAE 高级样板供应器
  - Channel Cards can now be used with AdvancedAE Advanced Pattern Providers.
- 重构频道卡接入方的连接流程与生命周期管理，提供统一扩展入口
  - Refactored Channel Card connection and lifecycle management behind a unified extension point.
- 样板上传界面改为 AE2 组件风格
  - Updated the pattern upload interface to use AE2-style components.

### Docs / 文档
- 增加镜像样板供应器与扩容卡的 GuideME 说明
  - Added GuideME documentation for the Mirror Pattern Provider and Expansion Cards.

## [1.5.5]

### Added / 新增
- 新增缺失下单功能（AE2 库存不足时仍然可发起合成计划请求，缺失材料会以紫色背景渲染提示玩家补充材料）
  - Added missing-item ordering support: crafting plan requests can now still be created when AE2 stock is insufficient, and missing materials are highlighted with a purple background to prompt replenishment.
- 新增撤回上传编码样板功能（按住 Shift 时上传按钮会变成撤回按钮，且仅能撤回上一次上传）
  - Added undo support for uploaded encoded patterns: holding Shift changes the upload button into an undo button, which can only revert the most recent upload.
- 并行处理单元新增可拆解回存储组件的配方支持
  - Added recipes to dismantle Parallel Processing Units back into Storage Components.

### Changed / 变更
- `/eap give_infinity_disks` 命令现仅允许 OP 及以上权限玩家执行
  - The `/eap give_infinity_disks` command can now only be executed by players with OP permissions or higher.

### Fixed / 修复
- 修复标签无线收发器界面中按下 `E` 键会直接退出 UI 的问题
  - Fixed an issue where pressing `E` in the Labeled Wireless Transceiver UI would immediately close the screen.
- 修复自动补充空白样板槽时，未检查样板槽内物品而导致的意外问题
  - Fixed an issue in auto-refilling blank pattern slots caused by not checking the existing item in the pattern slot.

## [1.5.4.1]

### Added / 新增
- 样板终端按钮显示新增开关控制按钮
  - Added a toggle button to control Pattern Terminal button visibility.

## [1.5.4]

### Added / 新增
- 样板终端新增系列倍增按钮
  - Added series multiplier buttons to the Pattern Terminal.
- 镜像绑定工具新增范围绑定功能
  - Added area binding support to the Mirror Binding Tool.
- 新增镜像样板供应器支持绑定 part 类型的样板供应器以及扩展样板供应器
  - Mirror Pattern Providers can now bind to part-type Pattern Providers and Extended Pattern Providers.
- 新增 4 个纪念品玩偶方块
  - Added 4 souvenir doll blocks.
- 唯一匹配时触发自动上传新增开关控制按钮
  - Added a toggle button for automatic upload when only one match is found.

### Changed / 变更
- 上传合成配方时搜索内容固定为 `crafting`
  - The search keyword is now fixed to `crafting` when uploading crafting recipes.
- 上传合成样板到装配矩阵适配 AE2CS 的陨石样板供应器
  - Uploading crafting patterns to the Assembler Matrix now supports AE2CS Meteorite Pattern Providers.
- 镜像绑定工具操作逻辑和 tips 提示对齐
  - Aligned Mirror Binding Tool interaction logic with its tips and prompts.
- AE2 合成进度界面打开机器 UI 时过滤掉镜像样板供应器
  - Mirror Pattern Providers are now filtered out when opening machine UIs from the AE2 crafting progress screen.

### Fixed / 修复
- 修复使用标签无线收发器时退出游戏无法保存的问题
  - Fixed an issue where changes to the Labeled Wireless Transceiver were not saved when leaving the game.
- 修复无线收发器满连接时模型顶面异常问题
  - Fixed abnormal top-face rendering on Wireless Transceivers when fully connected.
- 修正虚拟合成卡取消任务逻辑，改为全部发配完毕，且改用 `finishJob` 完成任务
  - Corrected Virtual Crafting Card task cancellation logic to wait until full dispatch completes and finish the task via `finishJob`.
- 修复使用内存卡刷取实体加速卡的 bug
  - Fixed a bug that allowed Entity Acceleration Cards to be duplicated via the Memory Card.

### Performance / 性能
- 大幅度优化标签无线收发器性能消耗
  - Significantly optimized the performance cost of the Labeled Wireless Transceiver.
- 优化无限磁盘的性能
  - Optimized infinite disk performance.

### Docs / 文档
- 修复 1.21.1 Guide 中图片只有中文没有英文图片的问题
  - Fixed missing English images in the 1.21.1 Guide.
- 修复 1.21.1 Guide 中部分标签路径错误问题
  - Fixed several incorrect tag paths in the 1.21.1 Guide.
- 超级速度核心 Guide 新增准确描述 `issue#70`
  - Added a more accurate Guide entry for the Super Speed Core (`issue#70`).

## [1.5.3]

### Added / 新增
- 增加镜像样板供应器，可通过镜像绑定工具实现与样板供应器/扩展样板供应器的连接
  - Added the Mirror Pattern Provider, which can be linked to Pattern Providers and Extended Pattern Providers using the Mirror Binding Tool.

### Changed / 变更
- 上传处理样板时，若供应器检索结果仅有一个目标，则自动上传该样板到该供应器
  - When uploading processing patterns, if provider lookup returns only one target, the pattern is uploaded automatically to that provider.
- JEI 书签相关操作适配新版 JEI 历史记录区域中的书签
  - Updated JEI bookmark-related actions to support bookmarks shown in the new JEI history area.
- 更换部分物品的模型材质
  - Updated models and textures for several items.
- 优化 AppFlux 升级槽兼容的实现方案
  - Optimized the AppFlux upgrade-slot compatibility implementation.
- 优化频道卡的连接处理逻辑
  - Optimized the Channel Card connection handling logic.

## [1.5.2]

### Added / 新增
- 添加 Ctrl+Q 快捷键从 JEI 编写样板功能（普通书签直接进入背包，带有配方类型的书签会触发样板自动上传）
  - Added Ctrl+Q shortcut to create patterns from JEI (regular bookmarks go directly to inventory, bookmarks with recipe types trigger automatic pattern upload)
- 虚拟合成卡适配量子计算机
  - Virtual Crafting Card now supports Quantum Computer
- 上传样板供应器选择界面新增右键置顶供应器条目功能
  - Added right-click to pin provider entries in the pattern upload provider selection screen

### Changed / 变更
- F 键搜索改为按键配置
  - F-key search is now configurable in keybindings
- 移除实体加速器的配方
  - Removed Entity Accelerator recipe

## [1.5.1]

### Added / 新增
- 标签无线收发器
  - Added Labeled Wireless Transceiver
- JEI 标签中键下单后，若该物品不可自动合成，会自动将物品名称写入 AE 搜索栏
  - When middle-click ordering from JEI and the item cannot be autocrafted, the item name is now written into the AE search bar automatically

### Changed / 变更
- 反转 Shift 上传样板的操作逻辑
  - Reversed the Shift pattern-upload behavior
- 虚拟合成卡改为完成任务而非取消任务，以便收到计划完成通知
  - Virtual Crafting Card now completes the task instead of cancelling it, so completion notifications are delivered

### Fixed / 修复
- 修复虚拟合成卡进入世界时的初始化异常问题
  - Fixed initialization errors when Virtual Crafting Cards load into the world

## [1.5.0]

### Added / 新增
- 新增超级装配矩阵速度核心
  - Added Super Assembler Matrix Speed Core
- 新增超级装配矩阵合成核心
  - Added Super Assembler Matrix Crafting Core
- 新增超级装配矩阵样板核心
  - Added Super Assembler Matrix Pattern Core

### Changed / 变更
- 更替无线收发器材质
  - Updated Wireless Transceiver textures
- 更替样板供应器状态控制器材质
  - Updated Network Pattern Controller textures
- 更替模组 logo
  - Updated mod logo
- 更替 ExtendedAE 依赖版本为最低 1.4.6
  - Raised minimum required ExtendedAE version to 1.4.6

## [1.4.6]

### Added / 新增
- 添加虚拟合成卡，可在供应器升级槽中终止即将完成的合成
  - Added the Virtual Crafting Card, allowing providers to abort near-finished jobs from their upgrade slot
- 为实体加速器提供红石控制模式，支持信号启停
  - Added redstone control support for the Entity Accelerator, enabling signal-based start/stop
- 新增“中间下单”功能，允许直接在合成计划中插入新的订单
  - Added the mid-order feature so new requests can be inserted directly into ongoing crafting plans
- 样板编码终端上传至装配矩阵需按住 Shift 点击编码按钮才会触发
  - Uploading crafting patterns to the Assembler Matrix now only triggers when Shift is held during encoding

### Fixed / 修复
- 修复吞噬盘与 AppFlux 联动配方异常的问题
  - Fixed the Devouring Disk recipe integration issue with AppFlux
- 修复合成计划界面与 ExtendedAE 冲突导致显示异常的问题
  - Fixed visual conflicts between the crafting plan screen and ExtendedAE features

## [1.4.5]

### Added / 新增
- 全新的智能倍增，极端情况下（合成深度 > 100万）不再造成由本模组引起的AE2计算合成树时数据包过大
  - Completely revamped Smart Multiplication, now prevents excessively large data packets caused by this mod when AE2 calculates crafting trees in extreme scenarios (crafting depth > 1 million)
- 添加智能倍增对AAE高级处理样板的支持
  - Added Smart Multiplication support for AAE Advanced Processing Patterns
- 添加单独供应器翻倍限制，可以设置单样物品发配数量上限（具体例子查看GuideME中的介绍）
  - Added individual provider doubling limit, allowing to set the maximum distribution quantity per item type (see the GuideME for specific examples)
- 添加本模组的GuideME介绍
  - Added GuideME introduction for this mod
- 添加上传样板列表自然排序功能
  - Added natural sorting functionality for the upload pattern list
- 添加合成计划字节数显示的格式化功能
  - Added formatted display for crafting plan byte count
- 添加部分物品用于磁盘合成（与AAE、APPFLUX、MEGA均有联动）
  - Add some items for disk synthesis (linked with AAE, APPFLUX, MEGA)

### Changed / 变更
- 调整实体加速器模型
  - Adjusted Entity Accelerator model
- 优化实体加速器性能
  - Optimized Entity Accelerator performance
- 调整接口倍增按钮位置
  - Adjusted the position of the interface multiplication button
- 去除智能倍增最小收益因子配置项
  - Removed the minimum benefit factor configuration option for Smart Multiplication
- 添加对MAE2版本的限制
  - Added version restrictions for MAE2
- 为部分文本添加翻译键支持，改善国际化体验
  - Added translation key support for some previously hardcoded text, improving internationalization experience
- 略微提升无线收发器基础硬度，锁定状态下挖掘速度降至10%
  - Slightly increased wireless transceiver base hardness, mining speed reduced to 10% when locked
- 调整部分物品合成配方
  - Adjust the synthesis formula of some items
- 优化本mod磁盘性能
  - Optimize the disk performance of this mod

### Fixed / 修复
- 修复供应器高亮在服务器中不显示的问题
  - Fixed the issue where provider highlighting was not displayed on servers
- 修复上传核心挖掘无掉落物和加速的问题
  - Fixed the issue where the upload core had no drops and acceleration when mined

## [1.4.4]
### Added / 新增
- 实体加速器支持对 AppliedFlux 存储电量的扣除
  - Entity Accelerator now supports deducting energy from AppliedFlux storage.
- 为无线收发器添加已使用频道数的 Jade 显示
  - Added Jade HUD display showing used channel count for Wireless Transceivers.
- 无线收发器支持绑定 FTB Teams，不同队伍将不再共用频率
  - Wireless Transceivers now support FTB Teams binding; different teams no longer share the same frequency.
- 频道卡新增潜行左键操作：绑定 team/uuid（必须绑定，否则无法连接无线收发器）
  - Channel Card: new Shift+LMB operation to bind team/uuid (binding required to connect to Wireless Transceivers).
- 添加使用扳手潜行左键无线收发器，可以快捷地调整频率
  - Added Shift+LMB with wrench on Wireless Transceivers to quickly adjust frequency.

### Changed / 变更
- 优化实体加速器性能与逻辑
  - Optimized Entity Accelerator performance and logic.

### Fixed / 修复
- 修复游戏未添加 JEI 时的崩溃问题
  - Fixed crash when JEI mod is not present.
- 修复选择上传样板供应器时，显示的名称为客户端语言
  - Fixed pattern provider names being displayed in client language when selecting upload targets.

## [1.4.3]
### ⚠️ 重要提醒 / Important Notice
- **更新会导致旧版的无限盘失效，如有需要请先导盘再更新**
  - **Updating will invalidate old infinite disks. Please export data before updating if needed.**

### Added / 新增
- 装配矩阵上传核心 - 现在必须在装配矩阵中添加该核心才能正常使用自动上传合成样板功能
  - Assembly Matrix Upload Core - now required in Assembly Matrix to use automatic pattern upload functionality.
- 频道卡 - 手持频道卡右键可调整频率，将频道卡放入AE设备将自动连接上同频率的本模组的无线收发器
  - Channel Card - right-click while holding to adjust frequency, placing in AE devices automatically connects to same-frequency wireless transceivers.

### Fixed / 修复
- 修复合成计划中添加缺失物品时，流体、MEK化学品出现错误书签
  - Fixed incorrect bookmarks for fluids and Mekanism chemicals when adding missing items in crafting plan.
- 修复吞噬万籁的寂静的重大bug
  - Fixed critical bug in Devourer of Cosmic Silence.
- 修复JEI模组不存在时导致的崩溃问题
  - Fixed crash when JEI mod is not present.

## [1.4.2]
### Added / 新增
- 添加实体加速器，最高可加速 1024 倍（配置文件可配置能耗、黑名单、额外消耗倍率名单）
  - Added Entity Accelerator block, capable of up to 1024× acceleration (configurable energy cost, blacklist, and extra consumption multiplier list).
- 添加实体加速卡系列，用于设置实体加速器加速倍率
  - Added Entity Acceleration Card series to configure acceleration multiplier for the Entity Accelerator.
- 添加物品“吞噬万籁的寂静”，可存储 21 亿种不同的资源，每种资源存储数量无上限（气体等物品须安装对应附属 mod）
  - Added item “Devourer of Cosmic Silence”: stores up to 2.1 billion distinct resources with unlimited quantity per type (gases and other types require respective addon mods).
- eae扩展样板管理界面添加F键搜索支持
  - Added F-key search support in Extended Pattern Management Terminal.
- 合成计划界面支持 Shift+点击取消自动添加缺失材料至 JEI 书签
  - Crafting Plan GUI: Shift-clicking cancel button auto-adds missing ingredients to JEI bookmarks.
- AE 合成暂停检查阈值配置项（默认值 100000）
  - Added config option for AE crafting pause threshold (default: 100000).
- 智能系列支持高级 AE 供应器
  - Smart series now supports Advanced AE Providers.
- 无线收发器支持重命名，Jade 可以在从节点显示主节点名称
  - Wireless Repeater supports renaming; Jade HUD displays master node name on slave terminals.
- 智能阻挡开启时自动启用原版阻挡
  - Enabling Smart Blocking now also activates Vanilla Blocking automatically.
- 调整样板制作数量显示上限
  - Adjusted display limit for pattern output quantity.
- 放宽扩展供应器样板手动倍增限制
  - Relaxed manual doubling restrictions for Extended Providers.
- 为ME接口添加倍增按钮用于倍增标记物品数量
  - Add a multiplier button to the ME interface for multiplying the marked item quantity
### Fixed / 修复
- 修复无线收发器频道限制与渲染问题
  - Fixed channel limit and rendering issues for Wireless Repeater.

## [1.4.1]
### Added / 新增
- 模组配置项：可设置智能倍增的最大倍数
  - Config option: set maximum multiplier for Smart Doubling.
- 上传样板搜索框：右键点击可清空文本
  - Right-clicking the pattern upload search box clears the text.
- 合成监控界面：打开样板供应器 UI 时自动跳转到该样板所在页数，并以彩虹高亮显示
  - Crafting monitor: auto-jumps to the page containing the pattern and highlights it with rainbow effect when opening the provider UI.
- 样板供应器 UI 标题现在显示为玩家自定义名称
  - Pattern Provider UI now displays the player-customized name as its title.
- 配置项：当产物数量达到指定值时启用智能倍增
  - Config option: enable Smart Doubling only when output amount reaches a specified threshold.

### Fixed / 修复
- 修复编码终端中空白配方无法覆盖已有编码样板的问题
  - Fixed issue where blank recipes couldn't overwrite existing encoded patterns in the Encoding Terminal.
- 修复非 AE 与 ExtendedAE 样板供应器无法发配材料的问题
  - Fixed issue where non-AE2 and non-ExtendedAE pattern providers failed to dispatch materials.

## [1.4.0-fix]
### Added / 新增
- JEI 书签优先用于编码样板匹配（书签越靠前，匹配优先级越高）
  - Use JEI bookmarks as primary hints for pattern encoding; earlier bookmarks have higher priority.
- 可配置：在编码样板上显示“由 <玩家名> 编写”
  - Configurable: show "Encoded by <player>" on encoded patterns.
- 可配置：智能翻倍模式支持轮询发配，提高多供应器/多目标的分摊与并发效率
  - Configurable: round-robin dispatch in Smart Doubling to improve distribution/concurrency across providers/targets.
- 内存卡：支持复制“智能阻挡”和“智能翻倍”相关设置
  - Memory Card: can copy settings related to Smart Block and Smart Doubling.
- 添加映射后，自动将本次新增的中文名写入搜索栏并立即应用筛选
  - After adding a mapping, auto-fill the newly added Chinese name into the search bar and apply filtering.
- 可配置：控制样板管理终端默认隐藏/显示槽位渲染
  - Configurable: control default slot rendering visibility in the Pattern Management Terminal.

### Fixed / 修复
- 修复模型材质渲染异常问题
  - Fixed an issue with model/texture rendering artifacts.

## [1.4.0]
### Added / 新增
- 添加智能倍增模式：一次性发配够需求量，降低后期下单卡顿
  - Added Smart Doubling mode: dispatch enough items upfront to reduce late-game order lag.
- 增加模组配置 UI 界面，可配置相关属性
  - Added in-game config UI for adjustable properties.
- 供应器支持启用/禁用智能倍增
  - Providers can enable/disable Smart Doubling.
- 扩展样板管理终端中添加按钮，可打开样板供应器对应机器的 UI 界面
  - Added a button in the Extended Pattern Management Terminal to open the provider's target machine UI.
- 无线收发器适配 Jade 显示信息
  - Wireless terminals now integrate with Jade HUD.
- 合成进度界面：Shift+左键跳转到对应机器 UI，Shift+右键跳转到对应供应器 UI
  - Crafting progress view: Shift+LMB jumps to machine UI; Shift+RMB to provider UI.
- 新增样板供应器状态控制器方块，连接到 ME 网络后可全局调整所有样板供应器三个模式的启用状态
  - Added a Provider State Controller block to toggle three modes globally when connected to the ME network.

## [1.3.3]
### Added / 新增
- ME 扩展样板管理终端：搜索命中槽位增加 18x18 边框与彩虹流转高亮
  - Added 18x18 border and rainbow highlight for search-hit slots in the Extended Pattern Terminal.
- 装配矩阵：新增锻造台与切石机配方上传
  - Assembler Matrix: added upload support for Smithing Table and Stonecutter recipes.
- 在 AE2 与 ExtendedAE 的终端与供应器中显示样板生产数量
  - Show pattern output amounts in AE2 and ExtendedAE terminals/providers.
- 增加并行处理单元系列，最高 1024 并行
  - New Parallel Processing Units, up to 1024-way parallelism.
- 新增：JEI 书签界面按 F 键自动搜索物品到 AE 终端
  - New: press F on JEI bookmarks to auto-search the item in the AE terminal.

### Fixed / 修复
- 修复同方块多样板供应器贴片误选供应器问题
  - Fixed provider mis-selection on blocks with multiple provider attachments.
- 修复多人游戏下智能阻挡按钮属性值显示不同步
  - Fixed desync of Smart Block button state in multiplayer.

### Docs / 文档
- 重要：与 modern ae2 additions 模组不兼容（加装后智能阻挡无效）
  - Important: incompatible with "modern ae2 additions" (Smart Block becomes ineffective when installed together).

## [1.3.2]
### Added / 新增
- 增加映射修改便捷功能（输入名称即可删除并重新添加）
  - Added quick mapping edit: re-add by typing the name to replace.
- 供应器新增高级阻挡模式：相同配方不再阻挡，直至该配方完成清空容器后再发配下一种（支持输入总成；总成内电路不受影响；催化剂槽内不可放置任意一个样板的输入物品）
  - Advanced Block mode for providers: do not block identical recipes; dispatch the next recipe only after the current one completes and the container is cleared (supports input assemblies; internal circuits unaffected; catalyst slot cannot accept inputs for any pattern).

### Fixed / 修复
- 修复石英切割刀 Shift+右键复制名称功能，且支持格雷大型机器不同配方类型子名称
  - Fixed Quartz Cutting Knife Shift+RMB name-copying; supports sub-names for different GT large machine recipe types.

### Docs / 文档
- 与 modernae 模组存在兼容性问题：同时安装不报错，但高级阻挡模式会失效
  - Compatibility issue with "modernae": no crash together, but Advanced Block mode becomes ineffective.
- 高级阻挡模式需同时开启“原版阻挡模式”和“高级阻挡模式”方可生效
  - Advanced Block mode requires both Vanilla Block Mode and Advanced Block Mode to be enabled.

## [1.3.1]
### Added / 新增
- 无线收发器支持：放下后默认从端、频率 1；支持镐子挖掘；支持 AE2 扳手 Shift+右键快速拆除；扳手右键可锁定/解锁收发器（锁定后无法更改主从与频道）
  - Wireless Repeater support: default slave and channel 1 when placed; mineable by pickaxe; AE2 wrench Shift+RMB to quickly break; wrench RMB to lock/unlock (locking prevents changing role/channel).
- 石英切割刀：Shift+右键实体可复制其名称到剪切板，便于命名样板供应器
  - Quartz Cutting Knife: Shift+RMB an entity to copy its name to clipboard for naming pattern providers.

### Fixed / 修复
- 修复 JEI 作弊模式下 Shift+左键无法获取物品的问题
  - Fixed inability to obtain items with Shift+LMB in JEI cheat mode.
- 修复同名供应器中其中一个满了不会上传到其他的问题（建议打开“未满且可见”模式）
  - Fixed issue where uploads wouldn't go to other providers if one with the same name was full (recommend enabling "Not Full & Visible" mode).

### Changed / 变更
- 无线收发器默认行为与交互方式调整（见 Added）
  - Adjusted default behavior and interactions for the Wireless Repeater (see Added).

## [1.3.0]
### Added / 新增
- 为处理样板添加快速上传功能
  - Added quick upload for processing patterns.
- 自动搜索改为采用映射表实现
  - Auto-search now implemented via a mapping table.

### Docs / 文档
- 可在 `/config/extendedae-plus/recipe_type_names.json` 修改映射名称
  - You can edit mapping names at `/config/extendedae-plus/recipe_type_names.json`.

## [1.2.2]
### Added / 新增
- JEI 中 Shift+左键自动拉取物品到背包；若 AE 中没有但可自动化合成，则跳转到下单界面
  - In JEI, Shift+LMB auto-pulls items to inventory; if not stored but craftable, jumps to the order screen.
- 上传样板到装配矩阵：新增已有样板检测；已有则不再上传，并在左下角提示玩家
  - Uploading patterns to the Assembler Matrix now checks existing ones; skips upload and notifies the player if already present.

### Fixed / 修复
- 修复上传样板到装配矩阵偶发失败的问题
  - Fixed occasional failures when uploading patterns to the Assembler Matrix.
- 修复一个可能引发偶发崩端的问题
  - Fixed an issue that could occasionally cause client crashes.

## [1.2.1-fix]
### Added / 新增
- 编码样板终端：编写合成样板时自动上传到装配矩阵（网络需有装配矩阵）
  - Pattern Encoding Terminal: auto-upload crafting patterns to the Assembler Matrix (requires it on the network).
- 鼠标中键点击某方块：若 AE 网络有库存，自动拉取到手上
  - Middle-click a block to pull it to hand if the AE network has stock.
- JEI 中对着物品鼠标中键：若网络有该物品的自动化方案，自动跳转到下单界面
  - In JEI, middle-clicking an item jumps to the order screen if a crafting plan exists.
- 支持在 Curios 槽位使用通用终端；量子卡可随时随地进行下单与拉取
  - Universal Terminal works in Curios slots; Quantum Card enables ordering/pulling anywhere.

### Changed / 变更
- 优化交互逻辑（减少奇怪的交互问题）
  - Improved interaction logic (reduces odd interaction issues).

### Docs / 文档
- 上述“中键拉取/跳转”功能需携带无线终端（放饰品槽也支持）
  - The middle-click pull/jump features require carrying a Wireless Terminal (Curios slot supported).

## [1.2.0-a]
### Added / 新增
- 新增无线收发器方块：可无线传输 ME 频道，支持跨维度（主方块区块需设置强加载）
  - Added Wireless Repeater block: transmits ME channels wirelessly across dimensions (keep the main block chunk-loaded).
- 为无线收发器添加抗卸载机制（重启后无需手动更新主端状态）
  - Added unload-resilience for the Wireless Repeater (no manual master-state refresh after restart).

### Changed / 变更
- 更改扩展样板管理终端：打开 UI 时默认隐藏所有样板
  - Extended Pattern Terminal: hide all patterns by default when opening the UI.

### Fixed / 修复
- 修复 JEI 无法正常搜索到物品的问题
  - Fixed an issue where JEI could not properly search for items.

### Performance / 性能
- 提升网络稳定性：无线收发器抗卸载机制
  - Improved network stability via the Wireless Repeater's unload-resilience.

### Docs / 文档
- 操作方法：空手右键切换主从；Shift+右键频道+1；Shift+左键频道-1；主端发信，从端收信
  - How-to: bare-hand RMB to toggle master/slave; Shift+RMB channel +1; Shift+LMB channel -1; master transmits, slave receives.

## [1.1.3-b]
### Added / 新增
- 配置项 `pageMultiplier`
  - Config option `pageMultiplier`.
- 打开样板编码终端时自动填充空白样板
  - Auto-fill blank patterns when opening the Pattern Encoding Terminal.

### Fixed / 修复
- 修复其他 AE 物品 UI 显示异常
  - Fixed display issues in other AE item UIs.
