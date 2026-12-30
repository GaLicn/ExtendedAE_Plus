package com.extendedae_plus.mixin.ae2.menu;

import appeng.menu.AEBaseMenu;
import appeng.menu.me.items.PatternEncodingTermMenu;
import com.extendedae_plus.compat.NeoECOAECompat;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = AEBaseMenu.class, remap = false)
public abstract class AEBaseMenuNeoEcoUploadGuardMixin {
    @Inject(method = "receiveClientAction", at = @At("HEAD"), cancellable = true)
    private void eap$protectNeoEcoManualUpload(String action, String payload, CallbackInfo ci) {
        if ("neoecoae:uploadPattern".equals(action)
                && (Object) this instanceof PatternEncodingTermMenu menu
                && menu.getPlayer() instanceof ServerPlayer player
                && NeoECOAECompat.isUploadPending(menu)) {
            player.sendSystemMessage(Component.translatable("extendedae_plus.upload_to_eco.uncertain"));
            ci.cancel();
        }
    }
}
