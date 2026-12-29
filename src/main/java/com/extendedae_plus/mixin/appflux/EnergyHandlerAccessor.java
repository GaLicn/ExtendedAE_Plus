package com.extendedae_plus.mixin.appflux;

import com.glodblock.github.appflux.common.me.energy.EnergyHandler;
import net.minecraftforge.common.capabilities.Capability;
import org.apache.commons.lang3.tuple.Pair;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.ArrayList;

@Mixin(value = EnergyHandler.class, remap = false)
public interface EnergyHandlerAccessor {
    @Accessor("HANDLERS")
    static ArrayList<Pair<Capability<?>, EnergyHandler.Handler<?>>> eap$getHandlers() {
        throw new AssertionError();
    }
}
