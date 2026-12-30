package com.extendedae_plus.mixin.ae2;

import appeng.api.networking.IGridNode;
import appeng.me.GridConnection;
import com.extendedae_plus.ae.wireless.WirelessConnection;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.Direction;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = GridConnection.class, remap = false)
public abstract class WirelessGridConnectionMixin {
    @WrapMethod(method = "create")
    private static GridConnection eap$preferPhysicalConnection(IGridNode a, IGridNode b, @Nullable Direction side,
            Operation<GridConnection> original) {
        var wireless = side == null ? null : WirelessConnection.beginPhysicalHandoff(a, b);
        try {
            return original.call(a, b, side);
        } finally {
            if (wireless != null) {
                wireless.endPhysicalHandoff();
            }
        }
    }
}
