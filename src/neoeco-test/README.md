# NeoECOAE 兼容测试

本测试针对 Minecraft 1.21.1 和 NeoForge，覆盖 ECO 上报式上传、空白样板返还、重复样板、写入结果不确定时的保护，以及可选依赖和旧版 Mixin 守卫。

```powershell
cmd /c 'gradlew.bat -PneoEcoUploadGameTest=api runGameTestServer'
cmd /c 'gradlew.bat -PneoEcoUploadGameTest=absent runGameTestServer'
cmd /c 'gradlew.bat -PneoEcoUploadGameTest=old -PneoEcoRuntimeVersion=21.2.0-beta4 runGameTestServer'
cmd /c 'gradlew.bat -PneoEcoUploadGameTest=old -PneoEcoRuntimeVersion=21.2.0-beta1 -PneoEcoLegacyMixin=true runGameTestServer'
cmd /c 'gradlew.bat -PneoEcoUploadGameTest=disk -PneoEcoRuntimeVersion=21.3.2 -Pneo_version=21.1.249 runGameTestServer'
```

`api` 使用模拟的 ECO 服务验证上传事务；`disk` 使用真实的 AE2 Pattern Disk 0.9.23 和 ECO 多方块。磁盘模组要求 NeoForge 21.1.241 或更新，因此仅该测试通过命令行临时覆盖 NeoForge 版本。不同测试使用独立运行目录，执行后应检查服务端日志中的测试汇总。
