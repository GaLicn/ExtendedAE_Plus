package com.extendedae_plus.mixin.advancedae.compat;

import appeng.api.networking.IManagedGridNode;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.upgrades.IUpgradeableObject;
import appeng.api.upgrades.UpgradeInventories;
import appeng.blockentity.AEBaseBlockEntity;
import com.extendedae_plus.ae.wireless.endpoint.GenericNodeEndpointImpl;
import com.extendedae_plus.api.bridge.CompatUpgradeProvider;
import com.extendedae_plus.api.bridge.IInterfaceWirelessLinkBridge;
import com.extendedae_plus.compat.UpgradeSlotCompat;
import com.extendedae_plus.util.wireless.ChannelCardConnectionController;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.ItemStack;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogicHost;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Dynamic;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** AdvancedAE 高级供应器的频道卡、升级槽和统一无线连接适配。 */
@Mixin(value = AdvPatternProviderLogic.class, priority = 900, remap = false)
public abstract class AdvPatternProviderLogicChannelCardMixin
        implements CompatUpgradeProvider, IInterfaceWirelessLinkBridge {
    @Unique private static final String EAP$UPGRADES_TAG = "eap_channel_card_upgrades";
    @Unique private static final String EAP$APPFLUX_UPGRADES_TAG = "upgrades";
    @Shadow @Final private AdvPatternProviderLogicHost host;
    @Shadow @Final private IManagedGridNode mainNode;

    @Unique private IUpgradeInventory eap$channelCardUpgrades = UpgradeInventories.empty();
    @Unique private ListTag eap$overflowUpgrades = new ListTag();
    @Unique private ChannelCardConnectionController eap$channelController;

    @Inject(method = "<init>(Lappeng/api/networking/IManagedGridNode;Lnet/pedroksl/advanced_ae/common/logic/AdvPatternProviderLogicHost;I)V", at = @At("TAIL"))
    private void eap$initChannelUpgrades(IManagedGridNode node, AdvPatternProviderLogicHost providerHost,
                                         int patternInventorySize, CallbackInfo ci) {
        if (!UpgradeSlotCompat.shouldManageLocalUpgradeInventory()) {
            return;
        }
        var machine = UpgradeSlotCompat.getMachineItem(providerHost);
        if (UpgradeSlotCompat.supportsChannelCard(machine)) {
            this.eap$channelCardUpgrades = UpgradeInventories.forMachine(
                    machine, 1, this::eap$onUpgradesChanged);
        }
    }

    @Inject(method = "writeToNBT", at = @At("TAIL"))
    private void eap$saveChannelUpgrades(CompoundTag tag, CallbackInfo ci) {
        if (UpgradeSlotCompat.shouldManageLocalUpgradeInventory() && this.eap$channelCardUpgrades.size() > 0) {
            this.eap$channelCardUpgrades.writeToNBT(tag, EAP$UPGRADES_TAG);
        } else {
            tag.remove(EAP$UPGRADES_TAG);
        }
        if (UpgradeSlotCompat.shouldManageLocalUpgradeInventory()) {
            tag.remove(EAP$APPFLUX_UPGRADES_TAG);
        }
        UpgradeSlotCompat.writeOverflowUpgrades(tag, this.eap$overflowUpgrades);
    }

    @WrapMethod(method = "readFromNBT")
    private void eap$loadChannelUpgrades(CompoundTag tag, Operation<Void> original) {
        var inventory = this.eap$getEffectiveUpgrades();
        boolean usesAppflux = inventory != this.eap$channelCardUpgrades;
        var migration = UpgradeSlotCompat.migrateUpgrades(tag,
                usesAppflux ? EAP$APPFLUX_UPGRADES_TAG : EAP$UPGRADES_TAG, inventory,
                usesAppflux ? EAP$UPGRADES_TAG : EAP$APPFLUX_UPGRADES_TAG);
        this.eap$overflowUpgrades = migration.overflow();
        if (!usesAppflux) {
            this.eap$channelCardUpgrades.readFromNBT(migration.data(), EAP$UPGRADES_TAG);
        }
        original.call(migration.data());
        this.eap$getChannelCardController().onLoaded();
    }

    @Inject(method = "addDrops", at = @At("TAIL"))
    private void eap$dropChannelUpgrades(List<ItemStack> drops, CallbackInfo ci) {
        if (UpgradeSlotCompat.shouldManageLocalUpgradeInventory()) {
            for (var stack : this.eap$channelCardUpgrades) {
                if (!stack.isEmpty()) drops.add(stack.copy());
            }
        }
        if (!this.eap$overflowUpgrades.isEmpty()) {
            UpgradeSlotCompat.addOverflowUpgradeDrops(this.eap$overflowUpgrades, drops);
        }
    }

    @Inject(method = "clearContent", at = @At("TAIL"))
    private void eap$clearChannelUpgrades(CallbackInfo ci) {
        if (UpgradeSlotCompat.shouldManageLocalUpgradeInventory()) {
            this.eap$channelCardUpgrades.clear();
        }
        this.eap$overflowUpgrades.clear();
        this.eap$getChannelCardController().onUnloaded();
    }

    @Dynamic("Applied Flux 的升级槽变更回调")
    @Inject(method = {"af_$onUpgradesChanged", "af_onUpgradesChanged"}, at = @At("TAIL"), require = 0)
    private void eap$onAppFluxUpgradesChanged(CallbackInfo ci) {
        this.eap$getChannelCardController().onUpgradesChanged();
    }

    @Override
    public IUpgradeInventory eap$getCompatUpgrades() {
        return this.eap$channelCardUpgrades;
    }

    @Override
    public ChannelCardConnectionController eap$getChannelCardController() {
        if (this.eap$channelController == null) {
            this.eap$channelController = new ChannelCardConnectionController(
                    this::eap$getEffectiveUpgrades,
                    this::eap$getFallbackOwner,
                    () -> new GenericNodeEndpointImpl(this.host::getBlockEntity, this.mainNode::getNode),
                    this::eap$notifyChanged,
                    this::eap$isClientSide);
            if (this.host.getBlockEntity() != null) {
                ChannelCardConnectionController.register(this.host.getBlockEntity(), this.eap$channelController);
            }
        }
        return this.eap$channelController;
    }

    @Override
    public IUpgradeInventory eap$getEffectiveUpgrades() {
        if (UpgradeSlotCompat.usesAppfluxUpgradeSlots() && (Object) this instanceof IUpgradeableObject upgradeable) {
            return upgradeable.getUpgrades();
        }
        return this.eap$channelCardUpgrades;
    }

    @Unique
    @Nullable
    private UUID eap$getFallbackOwner() {
        var node = this.mainNode != null ? this.mainNode.getNode() : null;
        return node != null ? node.getOwningPlayerProfileId() : null;
    }

    @Unique
    private boolean eap$isClientSide() {
        var blockEntity = this.host.getBlockEntity();
        return blockEntity != null && blockEntity.getLevel() != null && blockEntity.getLevel().isClientSide;
    }

    @Unique
    private void eap$onUpgradesChanged() {
        this.eap$getChannelCardController().onUpgradesChanged();
        this.host.saveChanges();
    }

    @Unique
    private void eap$notifyChanged() {
        this.host.saveChanges();
        if (this.host.getBlockEntity() instanceof AEBaseBlockEntity blockEntity) {
            blockEntity.markForUpdate();
        }
    }
}
