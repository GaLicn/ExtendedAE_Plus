package com.extendedae_plus.mixin.neoecoae.storage;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.me.service.StorageService;
import appeng.me.storage.NetworkStorage;
import com.extendedae_plus.api.storage.InfinityCellNetwork;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import it.unimi.dsi.fastutil.objects.Object2LongLinkedOpenHashMap;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = StorageService.class, remap = false)
public abstract class StorageServiceNotificationMixin {
    @Shadow @Final private NetworkStorage storage;
    @Shadow @Final private KeyCounter cachedAvailableStacks;
    @Shadow private boolean cachedStacksNeedUpdate;
    @Shadow protected abstract void postWatcherUpdate(AEKey key, long amount);
    @Unique private Object2LongLinkedOpenHashMap<AEKey> eap$notifications;
    @Unique private boolean eap$collectingNotifications;
    @Unique private boolean eap$dispatchingNotifications;

    // ECO 发布通知时缓存仍处于刷新状态。回调再次取库存会进入 AE2 原始刷新并重复累计差额。
    @WrapMethod(method = "updateCachedStacks")
    private void eap$notifyAfterRefresh(Operation<Void> original) {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || !server.isSameThread() || eap$collectingNotifications
                || !((InfinityCellNetwork) storage).eap$hasInfinityCell()) {
            original.call();
            return;
        }
        eap$collectingNotifications = true;
        try {
            original.call();
        } finally {
            eap$collectingNotifications = false;
        }
        var pending = eap$notifications;
        if (pending == null || pending.isEmpty() || eap$dispatchingNotifications) {
            return;
        }
        eap$dispatchingNotifications = true;
        try {
            while (!pending.isEmpty()) {
                var key = pending.firstKey();
                long amount = pending.removeFirstLong();
                if (cachedAvailableStacks.get(key) == amount) {
                    try {
                        postWatcherUpdate(key, amount);
                    } catch (RuntimeException | Error failure) {
                        if (!pending.containsKey(key)) {
                            pending.putAndMoveToFirst(key, amount);
                        }
                        cachedStacksNeedUpdate = true;
                        throw failure;
                    }
                }
            }
        } finally {
            eap$dispatchingNotifications = false;
        }
    }

    @Inject(method = "postWatcherUpdate", at = @At("HEAD"), cancellable = true)
    private void eap$queueFinalAmount(AEKey key, long amount, CallbackInfo ci) {
        if (eap$collectingNotifications) {
            if (eap$notifications == null) {
                eap$notifications = new Object2LongLinkedOpenHashMap<>();
            }
            eap$notifications.put(key, amount);
            ci.cancel();
        }
    }
}
