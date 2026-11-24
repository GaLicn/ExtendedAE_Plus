package cn.dancingsnow.neoecoae.storage;

public interface StorageListingVersion {
    long UNKNOWN = Long.MIN_VALUE;

    long neoecoae$listingVersion();

    Object neoecoae$listingIdentity();
}
