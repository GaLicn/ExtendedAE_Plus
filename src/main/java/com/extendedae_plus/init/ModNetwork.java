package com.extendedae_plus.init;

import com.extendedae_plus.ExtendedAEPlus;
import com.extendedae_plus.network.*;
import com.extendedae_plus.network.crafting.ForceCraftStartFlagC2SPacket;
import com.extendedae_plus.network.crafting.CraftingMonitorJumpC2SPacket;
import com.extendedae_plus.network.crafting.CraftingMonitorOpenProviderC2SPacket;
import com.extendedae_plus.network.crafting.ManualCraftingStatusS2CPacket;
import com.extendedae_plus.network.crafting.OpenCraftFromJeiC2SPacket;
import com.extendedae_plus.network.crafting.SetSearchTextS2CPacket;
import com.extendedae_plus.network.jei.SyncNetworkInventoryS2CPacket;
import com.extendedae_plus.network.meInterface.InterfaceAdjustConfigAmountC2SPacket;
import com.extendedae_plus.network.pattern.CancelPendingPatternC2SPacket;
import com.extendedae_plus.network.pattern.CreateCtrlQPatternC2SPacket;
import com.extendedae_plus.network.pattern.CreateAndUploadPatternC2SPacket;
import com.extendedae_plus.network.provider.*;
import com.extendedae_plus.network.upload.EncodeWithShiftFlagC2SPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

public final class ModNetwork {
    // 库存包增加连接状态，拒绝按旧格式解码的客户端或服务端。
    private static final String PROTOCOL_VERSION = "4";
    public static final SimpleChannel CHANNEL = NetworkRegistry.ChannelBuilder
            .named(new ResourceLocation(ExtendedAEPlus.MODID, "main"))
            .networkProtocolVersion(() -> PROTOCOL_VERSION)
            .clientAcceptedVersions(PROTOCOL_VERSION::equals)
            .serverAcceptedVersions(PROTOCOL_VERSION::equals)
            .simpleChannel();

    private static int id = 0;

    public static void register() {
        CHANNEL.messageBuilder(OpenProviderUiC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(OpenProviderUiC2SPacket::encode)
                .decoder(OpenProviderUiC2SPacket::decode)
                .consumerNetworkThread(OpenProviderUiC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(PickFromWirelessC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(PickFromWirelessC2SPacket::encode)
                .decoder(PickFromWirelessC2SPacket::decode)
                .consumerNetworkThread(PickFromWirelessC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(OpenCraftFromJeiC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(OpenCraftFromJeiC2SPacket::encode)
                .decoder(OpenCraftFromJeiC2SPacket::decode)
                .consumerNetworkThread(OpenCraftFromJeiC2SPacket::handle)
                .add();
        
        CHANNEL.messageBuilder(SetSearchTextS2CPacket.class, nextId(), NetworkDirection.PLAY_TO_CLIENT)  
                .encoder(SetSearchTextS2CPacket::encode)  
                .decoder(SetSearchTextS2CPacket::decode)  
                .consumerNetworkThread(SetSearchTextS2CPacket::handle)  
                .add();

        CHANNEL.messageBuilder(ForceCraftStartFlagC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(ForceCraftStartFlagC2SPacket::encode)
                .decoder(ForceCraftStartFlagC2SPacket::decode)
                .consumerNetworkThread(ForceCraftStartFlagC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(ManualCraftingStatusS2CPacket.class, nextId(), NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ManualCraftingStatusS2CPacket::encode)
                .decoder(ManualCraftingStatusS2CPacket::decode)
                .consumerNetworkThread(ManualCraftingStatusS2CPacket::handle)
                .add();

        CHANNEL.messageBuilder(PullFromJeiOrCraftC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(PullFromJeiOrCraftC2SPacket::encode)
                .decoder(PullFromJeiOrCraftC2SPacket::decode)
                .consumerNetworkThread(PullFromJeiOrCraftC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(EncodeWithShiftFlagC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(EncodeWithShiftFlagC2SPacket::encode)
                .decoder(EncodeWithShiftFlagC2SPacket::decode)
                .consumerNetworkThread(EncodeWithShiftFlagC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(ScaleEncodingPatternC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(ScaleEncodingPatternC2SPacket::encode)
                .decoder(ScaleEncodingPatternC2SPacket::decode)
                .consumerNetworkThread(ScaleEncodingPatternC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(UploadEncodedPatternToProviderC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(UploadEncodedPatternToProviderC2SPacket::encode)
                .decoder(UploadEncodedPatternToProviderC2SPacket::decode)
                .consumerNetworkThread(UploadEncodedPatternToProviderC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(RequestProvidersListC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(RequestProvidersListC2SPacket::encode)
                .decoder(RequestProvidersListC2SPacket::decode)
                .consumerNetworkThread(RequestProvidersListC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(ProvidersListS2CPacket.class, nextId(), NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ProvidersListS2CPacket::encode)
                .decoder(ProvidersListS2CPacket::decode)
                .consumerNetworkThread(ProvidersListS2CPacket::handle)
                .add();

        CHANNEL.messageBuilder(SetPatternHighlightS2CPacket.class, nextId(), NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SetPatternHighlightS2CPacket::encode)
                .decoder(SetPatternHighlightS2CPacket::decode)
                .consumerNetworkThread(SetPatternHighlightS2CPacket::handle)
                .add();

        CHANNEL.messageBuilder(com.extendedae_plus.network.SetBlockHighlightS2CPacket.class, nextId(), NetworkDirection.PLAY_TO_CLIENT)
                .encoder(com.extendedae_plus.network.SetBlockHighlightS2CPacket::encode)
                .decoder(com.extendedae_plus.network.SetBlockHighlightS2CPacket::decode)
                .consumerNetworkThread(com.extendedae_plus.network.SetBlockHighlightS2CPacket::handle)
                .add();

        CHANNEL.messageBuilder(SetProviderPageS2CPacket.class, nextId(), NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SetProviderPageS2CPacket::encode)
                .decoder(SetProviderPageS2CPacket::decode)
                .consumerNetworkThread(SetProviderPageS2CPacket::handle)
                .add();

        CHANNEL.messageBuilder(ToggleAdvancedBlockingC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(ToggleAdvancedBlockingC2SPacket::encode)
                .decoder(ToggleAdvancedBlockingC2SPacket::decode)
                .consumerNetworkThread(ToggleAdvancedBlockingC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(ToggleSmartDoublingC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(ToggleSmartDoublingC2SPacket::encode)
                .decoder(ToggleSmartDoublingC2SPacket::decode)
                .consumerNetworkThread(ToggleSmartDoublingC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(com.extendedae_plus.network.provider.SetPerProviderScalingLimitC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(com.extendedae_plus.network.provider.SetPerProviderScalingLimitC2SPacket::encode)
                .decoder(com.extendedae_plus.network.provider.SetPerProviderScalingLimitC2SPacket::decode)
                .consumerNetworkThread(com.extendedae_plus.network.provider.SetPerProviderScalingLimitC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(GlobalToggleProviderModesC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(GlobalToggleProviderModesC2SPacket::encode)
                .decoder(GlobalToggleProviderModesC2SPacket::decode)
                .consumerNetworkThread(GlobalToggleProviderModesC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(SetGlobalScalingLimitC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(SetGlobalScalingLimitC2SPacket::encode)
                .decoder(SetGlobalScalingLimitC2SPacket::decode)
                .consumerNetworkThread(SetGlobalScalingLimitC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(ToggleEntityTickerC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(ToggleEntityTickerC2SPacket::encode)
                .decoder(ToggleEntityTickerC2SPacket::decode)
                .consumerNetworkThread(ToggleEntityTickerC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(InterfaceAdjustConfigAmountC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(InterfaceAdjustConfigAmountC2SPacket::encode)
                .decoder(InterfaceAdjustConfigAmountC2SPacket::decode)
                .consumerNetworkThread(InterfaceAdjustConfigAmountC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(CraftingMonitorJumpC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(CraftingMonitorJumpC2SPacket::encode)
                .decoder(CraftingMonitorJumpC2SPacket::decode)
                .consumerNetworkThread(CraftingMonitorJumpC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(CraftingMonitorOpenProviderC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(CraftingMonitorOpenProviderC2SPacket::encode)
                .decoder(CraftingMonitorOpenProviderC2SPacket::decode)
                .consumerNetworkThread(CraftingMonitorOpenProviderC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(ChannelCardBindPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(ChannelCardBindPacket::encode)
                .decoder(ChannelCardBindPacket::decode)
                .consumerNetworkThread(ChannelCardBindPacket::handle)
                .add();

        CHANNEL.messageBuilder(SetWirelessFrequencyC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(SetWirelessFrequencyC2SPacket::encode)
                .decoder(SetWirelessFrequencyC2SPacket::decode)
                .consumerNetworkThread(SetWirelessFrequencyC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(LabelNetworkActionC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(LabelNetworkActionC2SPacket::encode)
                .decoder(LabelNetworkActionC2SPacket::decode)
                .consumerNetworkThread(LabelNetworkActionC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(LabelNetworkListC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(LabelNetworkListC2SPacket::encode)
                .decoder(LabelNetworkListC2SPacket::decode)
                .consumerNetworkThread(LabelNetworkListC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(LabelNetworkListS2CPacket.class, nextId(), NetworkDirection.PLAY_TO_CLIENT)
                .encoder(LabelNetworkListS2CPacket::encode)
                .decoder(LabelNetworkListS2CPacket::decode)
                .consumerNetworkThread(LabelNetworkListS2CPacket::handle)
                .add();

        CHANNEL.messageBuilder(CreateCtrlQPatternC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(CreateCtrlQPatternC2SPacket::encode)
                .decoder(CreateCtrlQPatternC2SPacket::decode)
                .consumerNetworkThread(CreateCtrlQPatternC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(CreateAndUploadPatternC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(CreateAndUploadPatternC2SPacket::encode)
                .decoder(CreateAndUploadPatternC2SPacket::decode)
                .consumerNetworkThread(CreateAndUploadPatternC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(CancelPendingPatternC2SPacket.class,nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(CancelPendingPatternC2SPacket::encode)
                .decoder(CancelPendingPatternC2SPacket::decode)
                .consumerNetworkThread(CancelPendingPatternC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(ReturnLastPatternC2SPacket.class,nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(ReturnLastPatternC2SPacket::encode)
                .decoder(ReturnLastPatternC2SPacket::decode)
                .consumerNetworkThread(ReturnLastPatternC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(SuperAssemblerMatrixUpdateS2CPacket.class, nextId(), NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SuperAssemblerMatrixUpdateS2CPacket::encode)
                .decoder(SuperAssemblerMatrixUpdateS2CPacket::decode)
                .consumerNetworkThread(SuperAssemblerMatrixUpdateS2CPacket::handle)
                .add();

        CHANNEL.messageBuilder(SuperAssemblerMatrixStatsS2CPacket.class, nextId(), NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SuperAssemblerMatrixStatsS2CPacket::encode)
                .decoder(SuperAssemblerMatrixStatsS2CPacket::decode)
                .consumerNetworkThread(SuperAssemblerMatrixStatsS2CPacket::handle)
                .add();

        CHANNEL.messageBuilder(SuperAssemblerMatrixActionC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(SuperAssemblerMatrixActionC2SPacket::encode)
                .decoder(SuperAssemblerMatrixActionC2SPacket::decode)
                .consumerNetworkThread(SuperAssemblerMatrixActionC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(TagInventoryFilterC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(TagInventoryFilterC2SPacket::encode)
                .decoder(TagInventoryFilterC2SPacket::decode)
                .consumerNetworkThread(TagInventoryFilterC2SPacket::handle)
                .add();

        CHANNEL.messageBuilder(SyncNetworkInventoryS2CPacket.class, nextId(), NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SyncNetworkInventoryS2CPacket::encode)
                .decoder(SyncNetworkInventoryS2CPacket::decode)
                .consumerNetworkThread(SyncNetworkInventoryS2CPacket::handle)
                .add();

        CHANNEL.messageBuilder(MemoryCardAreaC2SPacket.class, nextId(), NetworkDirection.PLAY_TO_SERVER)
                .encoder(MemoryCardAreaC2SPacket::encode)
                .decoder(MemoryCardAreaC2SPacket::decode)
                .consumerNetworkThread(MemoryCardAreaC2SPacket::handle)
                .add();
    }

    private static int nextId() { return id++; }
}
