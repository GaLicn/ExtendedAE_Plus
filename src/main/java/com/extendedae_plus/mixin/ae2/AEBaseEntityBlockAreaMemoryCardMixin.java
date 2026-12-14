package com.extendedae_plus.mixin.ae2;

import appeng.api.implementations.items.IMemoryCard;
import appeng.block.AEBaseEntityBlock;
import com.extendedae_plus.ae.MemoryCardArea;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = AEBaseEntityBlock.class, remap = false)
public abstract class AEBaseEntityBlockAreaMemoryCardMixin {
    @Redirect(method = "use", remap = true, at = @At(value = "INVOKE", remap = false,
            target = "Lappeng/api/implementations/items/IMemoryCard;getSettingsName(Lnet/minecraft/world/item/ItemStack;)Ljava/lang/String;"))
    private String eap$areaSettingsName(IMemoryCard card, ItemStack stack) {
        return MemoryCardArea.scopedSettingsName(card, stack);
    }
}
