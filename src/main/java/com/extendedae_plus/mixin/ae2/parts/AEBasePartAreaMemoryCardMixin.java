package com.extendedae_plus.mixin.ae2.parts;

import appeng.parts.AEBasePart;
import appeng.api.implementations.items.IMemoryCard;
import com.extendedae_plus.ae.MemoryCardArea;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = AEBasePart.class, remap = false)
public abstract class AEBasePartAreaMemoryCardMixin {
    @Inject(method = "onActivate", at = @At("HEAD"), cancellable = true)
    private void eap$pasteAreaOffhand(Player player, InteractionHand hand, Vec3 pos, CallbackInfoReturnable<Boolean> cir) {
        AEBasePart part = (AEBasePart) (Object) this;
        if (MemoryCardArea.isScopedOffhandTarget(part, player, hand)) {
            cir.setReturnValue(MemoryCardArea.pasteScopedOffhand(part, player));
        }
    }

    @Redirect(method = "useMemoryCard", at = @At(value = "INVOKE",
            target = "Lappeng/api/implementations/items/IMemoryCard;getSettingsName(Lnet/minecraft/world/item/ItemStack;)Ljava/lang/String;"))
    private String eap$areaSettingsName(IMemoryCard card, ItemStack stack) {
        return MemoryCardArea.scopedSettingsName(card, stack);
    }
}
