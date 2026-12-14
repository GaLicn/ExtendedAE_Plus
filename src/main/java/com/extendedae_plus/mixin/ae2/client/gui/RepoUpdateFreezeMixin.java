package com.extendedae_plus.mixin.ae2.client.gui;

import appeng.api.config.SortDir;
import appeng.api.config.SortOrder;
import appeng.api.config.ViewItems;
import appeng.api.stacks.AEKeyType;
import appeng.client.gui.me.common.Repo;
import appeng.client.gui.widgets.ISortSource;
import appeng.menu.me.common.GridInventoryEntry;
import appeng.util.prioritylist.IPartitionList;
import com.extendedae_plus.api.client.IRepoUpdateFreezeAccess;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Objects;
import java.util.Set;

@Mixin(value = Repo.class, remap = false)
public abstract class RepoUpdateFreezeMixin implements IRepoUpdateFreezeAccess {
    @Shadow
    @Final
    private ISortSource sortSrc;

    @Shadow
    private IPartitionList partitionList;

    @Shadow
    public abstract String getSearchString();

    @Unique
    private boolean eap$updatesFrozen;
    @Unique
    private boolean eap$fullUpdate;
    @Unique
    private boolean eap$rebuildView;
    @Unique
    private String eap$search;
    @Unique
    private SortOrder eap$sortOrder;
    @Unique
    private SortDir eap$sortDir;
    @Unique
    private ViewItems eap$viewMode;
    @Unique
    private Set<AEKeyType> eap$keyTypes = Set.of();
    @Unique
    private IPartitionList eap$partitionList;

    @Override
    public boolean eap$isUpdatesFrozen() {
        return this.eap$updatesFrozen;
    }

    @Override
    public void eap$setUpdatesFrozen(boolean frozen) {
        if (this.eap$updatesFrozen == frozen) {
            return;
        }
        this.eap$updatesFrozen = frozen;
        if (frozen) {
            this.eap$captureViewSettings();
            ((Repo) (Object) this).setPaused(true);
        }
    }

    @Inject(method = "handleUpdate(ZLjava/util/List;)V", at = @At("HEAD"), remap = false)
    private void eap$markFullUpdate(boolean fullUpdate, List<GridInventoryEntry> entries, CallbackInfo ci) {
        this.eap$fullUpdate = fullUpdate;
    }

    @Inject(method = "handleUpdate(ZLjava/util/List;)V", at = @At("RETURN"), remap = false)
    private void eap$finishFullUpdate(boolean fullUpdate, List<GridInventoryEntry> entries, CallbackInfo ci) {
        this.eap$fullUpdate = false;
    }

    @Inject(method = "updateView", at = @At("HEAD"), remap = false)
    private void eap$checkViewSettings(CallbackInfo ci) {
        if (!this.eap$updatesFrozen) {
            this.eap$rebuildView = false;
            return;
        }
        this.eap$rebuildView = this.eap$fullUpdate
                || !Objects.equals(this.eap$search, this.getSearchString())
                || this.eap$sortOrder != this.sortSrc.getSortBy()
                || this.eap$sortDir != this.sortSrc.getSortDir()
                || this.eap$viewMode != this.sortSrc.getSortDisplay()
                || !this.eap$keyTypes.equals(this.sortSrc.getSortKeyTypes())
                || this.eap$partitionList != this.partitionList;
        this.eap$captureViewSettings();
    }

    @ModifyExpressionValue(method = "updateView", at = @At(value = "INVOKE",
            target = "Lappeng/client/gui/me/common/Repo;isPaused()Z", remap = false), remap = false, require = 2)
    private boolean eap$rebuildWhenViewSettingsChange(boolean paused) {
        return paused && !this.eap$rebuildView;
    }

    @Unique
    private void eap$captureViewSettings() {
        this.eap$search = this.getSearchString();
        this.eap$sortOrder = this.sortSrc.getSortBy();
        this.eap$sortDir = this.sortSrc.getSortDir();
        this.eap$viewMode = this.sortSrc.getSortDisplay();
        this.eap$keyTypes = Set.copyOf(this.sortSrc.getSortKeyTypes());
        this.eap$partitionList = this.partitionList;
    }
}
