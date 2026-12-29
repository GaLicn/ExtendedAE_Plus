package com.extendedae_plus.mixin.advancedae.menu;

import appeng.menu.AEBaseMenu;
import appeng.menu.guisync.GuiSync;
import com.extendedae_plus.api.config.SmartDoublingMode;
import com.extendedae_plus.api.smartDoubling.IPatternProviderMenuDoublingSync;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingHolder;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.MenuType;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogicHost;
import net.pedroksl.advanced_ae.gui.advpatternprovider.AdvPatternProviderMenu;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AdvPatternProviderMenu.class)
public abstract class AdvPatternProviderMenuDoublingMixin implements IPatternProviderMenuDoublingSync {
    @Shadow(remap = false) @Final protected AdvPatternProviderLogic logic;

    @Unique @GuiSync(21) public SmartDoublingMode eap$smartDoublingMode = SmartDoublingMode.OFF;
    @Unique @GuiSync(22) public int eap$perProviderScalingLimit;

    @Inject(method = "broadcastChanges", at = @At("HEAD"))
    private void eap$syncSmartDoubling(CallbackInfo ci) {
        if (!((AEBaseMenu) (Object) this).isClientSide()) {
            this.eap$readSmartDoublingSettings();
        }
    }

    @Inject(method = "<init>(Lnet/minecraft/world/inventory/MenuType;ILnet/minecraft/world/entity/player/Inventory;Lnet/pedroksl/advanced_ae/common/logic/AdvPatternProviderLogicHost;)V",
            at = @At("TAIL"), remap = false)
    private void eap$initSmartSync(MenuType<? extends AdvPatternProviderMenu> menuType, int id,
            Inventory playerInventory, AdvPatternProviderLogicHost host, CallbackInfo ci) {
        this.eap$readSmartDoublingSettings();
    }

    @Unique
    private void eap$readSmartDoublingSettings() {
        var holder = this.eap$getSmartDoublingHolder();
        if (holder != null) {
            this.eap$smartDoublingMode = holder.eap$getSmartDoublingMode();
            this.eap$perProviderScalingLimit = holder.eap$getProviderSmartDoublingLimit();
        }
    }

    @Override
    public @Nullable ISmartDoublingHolder eap$getSmartDoublingHolder() {
        return this.logic instanceof ISmartDoublingHolder holder ? holder : null;
    }

    @Override
    public SmartDoublingMode eap$getSmartDoublingModeSynced() {
        return this.eap$smartDoublingMode;
    }

    @Override
    public int eap$getScalingLimit() {
        return this.eap$perProviderScalingLimit;
    }
}
