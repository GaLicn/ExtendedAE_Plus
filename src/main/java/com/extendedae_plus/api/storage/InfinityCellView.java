package com.extendedae_plus.api.storage;

/** 声明驱动器按底层存储的列表语义转发；未过滤时不得读取或修改已有前缀，重复列举不得改变存储状态。 */
public interface InfinityCellView {
    boolean eap$hasUnfilteredCellListing();
}
