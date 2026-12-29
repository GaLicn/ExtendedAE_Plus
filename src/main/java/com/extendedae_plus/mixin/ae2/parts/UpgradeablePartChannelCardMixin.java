package com.extendedae_plus.mixin.ae2.parts;

import appeng.api.upgrades.IUpgradeableObject;
import appeng.parts.AEBasePart;
import appeng.parts.automation.IOBusPart;
import appeng.parts.automation.UpgradeablePart;
import appeng.parts.storagebus.StorageBusPart;
import com.extendedae_plus.ae.wireless.endpoint.GenericNodeEndpointImpl;
import com.extendedae_plus.api.bridge.IInterfaceWirelessLinkBridge;
import com.extendedae_plus.util.wireless.ChannelCardConnectionController;
import com.glodblock.github.extendedae.common.parts.base.PartSpecialStorageBus;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 复用可升级部件的升级槽变更回调，覆盖输入、输出及存储总线。 */
@Mixin(value = UpgradeablePart.class, remap = false)
public abstract class UpgradeablePartChannelCardMixin implements IInterfaceWirelessLinkBridge, IUpgradeableObject {
    @Unique @Nullable
    private ChannelCardConnectionController eap$channelController;

    @Inject(method = {"onUpgradesChanged", "readFromNBT"}, at = @At("TAIL"))
    private void eap$refreshChannelController(CallbackInfo ci) {
        var controller = eap$getChannelCardController();
        if (controller != null) {
            controller.onUpgradesChanged();
        }
    }

    @Override
    public @Nullable ChannelCardConnectionController eap$getChannelCardController() {
        var part = (AEBasePart) (Object) this;
        if (eap$channelController == null
                && (part instanceof IOBusPart || part instanceof StorageBusPart || part instanceof PartSpecialStorageBus)) {
            eap$channelController = new ChannelCardConnectionController(
                    this::getUpgrades,
                    () -> {
                        var node = part.getActionableNode();
                        return node == null ? null : node.getOwningPlayerProfileId();
                    },
                    () -> new GenericNodeEndpointImpl(part::getBlockEntity, part::getActionableNode),
                    () -> part.getHost().markForUpdate(),
                    part::isClientSide);
        }
        return eap$channelController;
    }
}
