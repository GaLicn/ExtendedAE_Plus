package com.extendedae_plus.common.definitions;

import appeng.core.localization.LocalizationEnum;

public enum EAPText implements LocalizationEnum {
    AdvancedBlocking("Smart Blocking", Type.TOOLTIP),
    AdvancedBlockingEnabled("Will not block the same recipe type (requires vanilla blocking mode enabled)", Type.TOOLTIP),
    AdvancedBlockingDisabled("Use vanilla blocking logic", Type.TOOLTIP),
    SmartDoubling("Smart Doubling", Type.TOOLTIP),
    SmartDoublingEnabled("Intelligently double processing patterns based on request quantity", Type.TOOLTIP),
    SmartDoublingDisabled("Off. Send one craft at a time.", Type.TOOLTIP),
    SmartDoublingMachineAware("Machine-aware. Size each batch to fit the available input slots.", Type.TOOLTIP),
    SmartDoublingLegacy("Legacy. Size batches by the requested quantity.", Type.TOOLTIP);


    private final String englishText;
    private final Type type;

    EAPText(String englishText, Type type) {
        this.englishText = englishText;
        this.type = type;
    }

    public String getEnglishText() {
        return this.englishText;
    }

    public String getTranslationKey() {
        return String.format("%s.%s.%s", this.type.root, "extendedae_plus", this.name());
    }

    private enum Type {
        GUI("gui"),
        TOOLTIP("gui.tooltips");

        private final String root;

        Type(String root) {
            this.root = root;
        }
    }
}
