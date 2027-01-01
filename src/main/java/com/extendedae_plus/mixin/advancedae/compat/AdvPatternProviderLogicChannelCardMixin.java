package com.extendedae_plus.mixin.advancedae.compat;

import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.security.IActionSource;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.upgrades.IUpgradeableObject;
import appeng.api.upgrades.UpgradeInventories;
import appeng.blockentity.AEBaseBlockEntity;
import com.extendedae_plus.ae.wireless.endpoint.GenericNodeEndpointImpl;
import com.extendedae_plus.api.bridge.CompatUpgradeProvider;
import com.extendedae_plus.api.bridge.InterfaceWirelessLinkBridge;
import com.extendedae_plus.compat.UpgradeSlotCompat;
import com.extendedae_plus.util.wireless.ChannelCardConnectionController;
import java.util.List;
import java.util.UUID;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.HolderLookup;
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

/** AdvancedAE 供应器仅保留升级槽来源，频道连接交给统一控制器。 */
@Mixin(value = AdvPatternProviderLogic.class, priority = 900, remap = false)
public abstract class AdvPatternProviderLogicChannelCardMixin
        implements CompatUpgradeProvider, InterfaceWirelessLinkBridge {
    @Shadow @Final private AdvPatternProviderLogicHost host;
    @Shadow @Final private IManagedGridNode mainNode;
    @Shadow @Final private IActionSource actionSource;

    @Unique private IUpgradeInventory eap$channelCardUpgrades = UpgradeInventories.empty();
    @Unique private ListTag eap$overflowUpgrades = new ListTag();
    @Unique private ChannelCardConnectionController eap$channelController;

    @Inject(method = "<init>(Lappeng/api/networking/IManagedGridNode;Lnet/pedroksl/advanced_ae/common/logic/AdvPatternProviderLogicHost;I)V", at = @At("TAIL"))
    private void eap$initChannelCardUpgrades(IManagedGridNode mainNode, AdvPatternProviderLogicHost host,
                                             int patternInventorySize, CallbackInfo ci) {
        if (!UpgradeSlotCompat.shouldManageLocalUpgradeInventory()) {
            return;
        }
        var machine = UpgradeSlotCompat.getMachineItem(host);
        if (UpgradeSlotCompat.supportsChannelCard(machine)) {
            this.eap$channelCardUpgrades = UpgradeInventories.forMachine(
                    machine, 1, this::eap$onChannelCardChanged);
        }
    }

    @Unique
    private static final String EAP$LOCAL_UPGRADES_TAG = "eap_channel_card_upgrades";

    @WrapMethod(method = "writeToNBT")
    private void eap$writeUpgrades(CompoundTag tag, HolderLookup.Provider registries, Operation<Void> original) {
        UpgradeSlotCompat.writeProviderUpgrades(this.host, this.eap$getEffectiveUpgrades(), this.eap$channelCardUpgrades,
                EAP$LOCAL_UPGRADES_TAG, this.eap$overflowUpgrades, tag, registries, original);
    }

    @WrapMethod(method = "readFromNBT")
    private void eap$readUpgrades(CompoundTag tag, HolderLookup.Provider registries, Operation<Void> original) {
        boolean appflux = UpgradeSlotCompat.usesAppfluxUpgradeSlots();
        var inventory = appflux ? this.eap$getEffectiveUpgrades() : this.eap$channelCardUpgrades;
        boolean ownsData = inventory != null && UpgradeSlotCompat.ownsUpgradeData(this.host, inventory);
        CompoundTag logicTag = tag;
        if (appflux && ownsData) {
            var migration = UpgradeSlotCompat.migrateUpgrades(tag, "upgrades", inventory,
                    EAP$LOCAL_UPGRADES_TAG, registries);
            this.eap$overflowUpgrades = migration.overflow();
            logicTag = migration.data();
        } else {
            var migration = UpgradeSlotCompat.migrateUpgrades(tag, EAP$LOCAL_UPGRADES_TAG,
                    this.eap$channelCardUpgrades, !appflux && ownsData ? "upgrades" : null, registries);
            this.eap$overflowUpgrades = migration.overflow();
            this.eap$channelCardUpgrades.readFromNBT(migration.data(), EAP$LOCAL_UPGRADES_TAG, registries);
            if (appflux) {
                logicTag = tag.copy();
                logicTag.remove("upgrades");
            }
        }
        original.call(logicTag, registries);
        this.eap$getChannelCardController().onLoaded();
    }

    @Inject(method = "addDrops", at = @At("TAIL"))
    private void eap$dropChannelCardUpgrades(List<ItemStack> drops, CallbackInfo ci) {
        if (UpgradeSlotCompat.shouldManageLocalUpgradeInventory()) {
            for (var stack : this.eap$channelCardUpgrades) {
                if (!stack.isEmpty()) drops.add(stack.copy());
            }
        }
        if (!this.eap$overflowUpgrades.isEmpty()) {
            UpgradeSlotCompat.addOverflowUpgradeDrops(this.eap$overflowUpgrades, drops,
                    this.host.getBlockEntity().getLevel().registryAccess());
        }
    }

    @Inject(method = "clearContent", at = @At("TAIL"))
    private void eap$clearChannelCardUpgrades(CallbackInfo ci) {
        if (UpgradeSlotCompat.shouldManageLocalUpgradeInventory()) {
            this.eap$channelCardUpgrades.clear();
        }
        this.eap$overflowUpgrades.clear();
        this.eap$getChannelCardController().onUnloaded();
    }

    @Dynamic("AdvancedAE 的 Applied Flux 升级槽回调")
    @Inject(method = "af_onUpgradesChanged", at = @At("TAIL"), require = 0)
    private void eap$onAppfluxChannelCardChanged(CallbackInfo ci) {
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
                    this::eap$notifyHostChanged,
                    this::eap$isClientSide);
            if (this.host.getBlockEntity() != null) {
                ChannelCardConnectionController.register(this.host.getBlockEntity(), this.eap$channelController);
            }
        }
        return this.eap$channelController;
    }

    @Override
    public IUpgradeInventory eap$getEffectiveUpgrades() {
        if (UpgradeSlotCompat.usesAppfluxUpgradeSlots() && (Object) this instanceof IUpgradeableObject upgrades) {
            return upgrades.getUpgrades();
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
    private void eap$onChannelCardChanged() {
        this.eap$getChannelCardController().onUpgradesChanged();
        this.host.saveChanges();
    }

    @Unique
    private void eap$notifyHostChanged() {
        this.host.saveChanges();
        if (this.host.getBlockEntity() instanceof AEBaseBlockEntity blockEntity) {
            blockEntity.markForUpdate();
        }
    }

}
