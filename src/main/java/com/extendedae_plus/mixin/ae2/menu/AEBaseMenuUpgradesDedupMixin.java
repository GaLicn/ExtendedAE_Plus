package com.extendedae_plus.mixin.ae2.menu;

import appeng.api.upgrades.IUpgradeInventory;
import appeng.menu.AEBaseMenu;
import appeng.menu.SlotSemantics;
import appeng.menu.implementations.PatternProviderMenu;
import com.extendedae_plus.compat.UpgradeSlotCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applied Flux、ExpandedAE 等模组可能在样板供应器菜单构造期间重复注册同一组升级槽。
 * 对已注册频道卡支持的样板供应器，在已有升级槽时取消后续注册，避免重复显示。
 */
@Mixin(value = AEBaseMenu.class, priority = 2000, remap = false)
public abstract class AEBaseMenuUpgradesDedupMixin {

    @Inject(method = "setupUpgrades(Lappeng/api/upgrades/IUpgradeInventory;)V", at = @At("HEAD"), cancellable = true)
    private void eap$dedupPatternProviderUpgradeSlots(IUpgradeInventory upgrades, CallbackInfo ci) {
        var menu = (AEBaseMenu) (Object) this;
        if (menu instanceof PatternProviderMenu
                && !menu.getSlots(SlotSemantics.UPGRADE).isEmpty()
                && UpgradeSlotCompat.supportsChannelCard(UpgradeSlotCompat.getMachineItem(menu.getTarget()))) {
            ci.cancel();
        }
    }
}
