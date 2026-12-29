# 吞噬盘插入 API

ExtendedAE-Plus 提供服务端 Java API，可将 AE2 资源按 `BigInteger` 数量一次写入指定吞噬盘。Minecraft 1.21.1 NeoForge 和 1.20.1 Forge 使用相同签名。

开发时依赖目标版本的 ExtendedAE-Plus 和 AE2。运行环境安装包含此 API 的 ExtendedAE-Plus 及其必需依赖，模组 ID 为 `extendedae_plus`。

## 调用入口

入口位于 `com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory`。

| 目标 | 调用方式 |
| --- | --- |
| 调用方持有的未挂载吞噬盘 | `static BigInteger insert(ServerLevel level, ItemStack stack, AEKey what, BigInteger amount, Actionable mode)` |
| 驱动器或其他宿主已挂载的吞噬盘 | `BigInteger insert(AEKey what, BigInteger amount, Actionable mode)` |

在当前世界的逻辑服务端线程调用。未挂载时传入实际持有的物品堆栈，并由调用方保存该堆栈的变更。已挂载时使用宿主持有的当前库存，盘位换盘或配置更新后重新获取。AE2 驱动器可以通过 `IChestOrDrive#getOriginalCellInventory(int)` 取得库存。

## 参数与结果

- `what` 为 AE2 资源键。`amount` 使用该资源键的原生数量单位，例如物品按个，标准流体按 mB。
- `SIMULATE` 返回预计接受的数量，保留物品堆栈和磁盘库存状态。`MODULATE` 执行实际写入，更新世界存储数据并通知挂载宿主保存。
- 返回值为接受量。吞噬盘全量接受或返回 `BigInteger.ZERO`。空堆栈、非吞噬盘、非正数量、分区过滤拒绝及现有的嵌套磁盘限制均返回零。根据实际写入的返回值扣减来源数量。

磁盘精确保留超过 `Long.MAX_VALUE` 的资源数量。AE2 网络的库存列表仍按 `long` 上限显示，提取使用 AE2 的常规 `long` 接口。已挂载库存的直接写入绕过驱动器灯效包装层，网络缓存由 AE2 在服务端 tick 中刷新。需要在同一 tick 读取更新后的 AE2 网络缓存时，可在写入后调用对应存储服务的 `invalidateCache()`。

## 存档与故障处理

吞噬盘的物品堆栈保存 UUID 和数量摘要。实际库存位于世界目录的 `data/infinity_biginteger_cells.dat`。备份或恢复时应使用同一时间点的世界数据和物品堆栈。

- 同一 Minecraft 版本沿用 v2 文件名和字段。1.20.1 与 1.21.1 的 AE2 资源键编码不同，不能直接互换存档。缺少版本号及更早的存档格式需要先核对来源。
- 已有文件无法读取、格式版本不符、键与数量列表不匹配，或多个有效记录共用同一 UUID 时，本次世界会话会停用吞噬盘存储，插入返回零。停服后保留原文件，检查服务端日志与备份，修复后再启动。
- 物品堆栈已有 UUID 但找不到对应库存时，插入同样返回零。请核对世界与磁盘的来源，避免将该堆栈当作空盘使用。
- 暂时无法解析的资源不参与可用数量统计。保存时保留其原始资源键和数量 NBT。恢复缺失的模组或注册项并重新加载世界后，可再次尝试解析。
- 网络按资源将普通盘与吞噬盘的合计数量限制为 `Long.MAX_VALUE`。盘内仍保存精确值。即使修改的盘只有一张，世界保存时仍会写入完整文件，未修改的磁盘复用已有 NBT。

## Java 示例

```java
import appeng.api.config.Actionable;
import appeng.api.implementations.blockentities.IChestOrDrive;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.math.BigInteger;

final class DevourerExample {
    static BigInteger insertIron(ServerLevel level, ItemStack disk) {
        AEKey iron = AEItemKey.of(Items.IRON_INGOT);
        BigInteger amount = BigInteger.TEN.pow(30);
        return InfinityBigIntegerCellInventory.insert(level, disk, iron, amount, Actionable.MODULATE);
    }

    static BigInteger insertIntoSlot(IChestOrDrive drive, int slot, AEKey what, BigInteger amount) {
        if (drive.getOriginalCellInventory(slot) instanceof InfinityBigIntegerCellInventory inventory) {
            return inventory.insert(what, amount, Actionable.MODULATE);
        }
        return BigInteger.ZERO;
    }
}
```
