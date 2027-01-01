package com.extendedae_plus.mixin.ae2.helpers;

import appeng.api.networking.IManagedGridNode;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.upgrades.UpgradeInventories;
import appeng.helpers.InterfaceLogic;
import appeng.helpers.InterfaceLogicHost;
import com.extendedae_plus.api.bridge.CompatUpgradeProvider;
import com.extendedae_plus.compat.UpgradeSlotCompat;
import com.extendedae_plus.mixin.ae2.accessor.InterfaceLogicInvoker;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * 为ME接口增加升级槽数量
 * - 没有AppliedFlux时：从1个增加到2个
 * - 有AppliedFlux时：从2个增加到3个
 */
@Mixin(value = InterfaceLogic.class, priority = 1100, remap = false)
public abstract class InterfaceLogicUpgradesMixin implements CompatUpgradeProvider {

    @Shadow(remap = false)
    @Final
    @Mutable
    private IUpgradeInventory upgrades;

    @Shadow
    protected InterfaceLogicHost host;

    @Unique
    private ListTag eap$overflowUpgrades = new ListTag();

    @Unique
    private IUpgradeInventory eap$compatUpgrades;


    /**
     * 在AppliedFlux之后进一步增加升级槽数量
     * mixin优先级设置为1100，确保在AppliedFlux的mixin之后执行
     */
    @Inject(method = "<init>(Lappeng/api/networking/IManagedGridNode;Lappeng/helpers/InterfaceLogicHost;Lnet/minecraft/world/item/Item;I)V",
            at = @At("TAIL"), remap = false)
    private void eap$expandUpgradesAfterAppliedFlux(IManagedGridNode gridNode, InterfaceLogicHost host, Item is, int slots, CallbackInfo ci) {
        if (!UpgradeSlotCompat.supportsChannelCard(is)) {
            return;
        }
        boolean hasAppliedFlux = ModList.get().isLoaded("appflux");
        int currentSlots = this.upgrades.size();
        int targetSlots;
        
        if (hasAppliedFlux) {
            // AppliedFlux已经将升级槽从1增加到2，我们再增加1个变成3
            targetSlots = 3;
        } else {
            // 没有AppliedFlux，从原始的1增加到2
            targetSlots = 2;
        }
        
        // 只有当当前槽数小于目标槽数时才需要扩展
        if (currentSlots < targetSlots) {
            this.upgrades = UpgradeInventories.forMachine(is, targetSlots,
                    () -> ((InterfaceLogicInvoker) (Object) this).eap$onUpgradesChanged());
            
            // 设置兼容升级槽
            if (UpgradeSlotCompat.shouldManageLocalUpgradeInventory()) {
                this.eap$compatUpgrades = this.upgrades;
            }
        }
    }

    @WrapMethod(method = "readFromNBT")
    private void eap$readUpgrades(CompoundTag tag, HolderLookup.Provider registries, Operation<Void> original) {
        var migration = UpgradeSlotCompat.migrateUpgrades(tag, "upgrades", this.upgrades, null, registries);
        this.eap$overflowUpgrades = migration.overflow();
        original.call(migration.data(), registries);
    }

    @Inject(method = "writeToNBT", at = @At("TAIL"))
    private void eap$writeOverflowUpgrades(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        UpgradeSlotCompat.writeOverflowUpgrades(tag, this.eap$overflowUpgrades);
    }

    @Inject(method = "addDrops", at = @At("TAIL"))
    private void eap$dropOverflowUpgrades(List<ItemStack> drops, CallbackInfo ci) {
        if (!this.eap$overflowUpgrades.isEmpty()) {
            UpgradeSlotCompat.addOverflowUpgradeDrops(this.eap$overflowUpgrades, drops,
                    this.host.getBlockEntity().getLevel().registryAccess());
        }
    }

    @Inject(method = "clearContent", at = @At("TAIL"))
    private void eap$clearOverflowUpgrades(CallbackInfo ci) {
        this.eap$overflowUpgrades.clear();
    }

    @Override
    public IUpgradeInventory eap$getCompatUpgrades() {
        return this.eap$compatUpgrades != null ? this.eap$compatUpgrades : this.upgrades;
    }
}
