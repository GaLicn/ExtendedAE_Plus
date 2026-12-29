package com.extendedae_plus.api.bridge;

import com.extendedae_plus.util.wireless.ChannelCardConnectionController;
import org.jetbrains.annotations.Nullable;

import java.util.List;

import java.util.Set;

/**
 * 由方块实体实现，依据宿主生命周期管理频道卡控制器。
 *
 * <p>控制器的回调持有宿主引用（如 {@code () -> this.host.getBlockEntity()}）。
 * 静态 WeakHashMap 的值会通过该引用使作为键的宿主保持强可达，阻止条目及其关联的 Level 被回收。
 * 由宿主持有控制器集合可使引用环随宿主一并回收。</p>
 */
public interface InterfaceChannelCardOwner {

    /** 仅在首次注册时分配控制器集合。 */
    @Nullable Set<ChannelCardConnectionController> eap$getChannelCardControllers(boolean create);

    default void eap$loadChannelCardControllers() {
        for (var controller : eap$snapshotChannelCardControllers()) {
            controller.onLoaded();
        }
    }

    default void eap$unloadChannelCardControllers() {
        // 保留已注册控制器，供同一宿主再次进入世界时恢复订阅。
        for (var controller : eap$snapshotChannelCardControllers()) {
            controller.onUnloaded();
        }
    }

    private List<ChannelCardConnectionController> eap$snapshotChannelCardControllers() {
        var controllers = eap$getChannelCardControllers(false);
        if (controllers == null) {
            return List.of();
        }
        synchronized (controllers) {
            return List.copyOf(controllers);
        }
    }
}
