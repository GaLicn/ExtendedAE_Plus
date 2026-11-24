package cn.dancingsnow.neoecoae.storage;

import appeng.api.stacks.AEKey;

import java.util.function.Consumer;
import java.util.function.ObjLongConsumer;

public interface StorageListingDelta extends StorageListingVersion {
    boolean neoecoae$visitListingChanges(long since, long current, Consumer<AEKey> visitor);
    boolean neoecoae$visitListingChanges(long since, long current, ObjLongConsumer<AEKey> visitor);

    long neoecoae$listedAmount(AEKey key);
}
