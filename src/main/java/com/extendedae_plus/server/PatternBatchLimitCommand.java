package com.extendedae_plus.server;

import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.parts.IPartHost;
import appeng.helpers.patternprovider.PatternContainer;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import appeng.menu.AEBaseMenu;
import com.extendedae_plus.ExtendedAEPlus;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingHolder;
import com.extendedae_plus.compat.AdvancedAEPatternProviderCompat;
import com.extendedae_plus.util.ModCheckUtils;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

@EventBusSubscriber(modid = ExtendedAEPlus.MODID)
public final class PatternBatchLimitCommand {
    private static final String MESSAGE = "command.extendedae_plus.patternlimit.";
    private static final Map<ServerPlayer, Request> requests = new WeakHashMap<>();

    private record Request(WeakReference<PatternContainer> target, int slot, @Nullable Integer limit) {}

    private PatternBatchLimitCommand() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("eap")
                .then(Commands.literal("patternlimit")
                        .executes(ctx -> {
                            ctx.getSource().sendSuccess(() -> Component.translatable(MESSAGE + "usage"), false);
                            return 1;
                        })
                        .then(Commands.argument("slot", IntegerArgumentType.integer(1))
                                .executes(ctx -> request(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "slot"), null))
                                .then(Commands.argument("limit", IntegerArgumentType.integer(0))
                                        .executes(ctx -> request(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "slot"),
                                                IntegerArgumentType.getInteger(ctx, "limit")))))));
    }

    private static int request(CommandSourceStack source, int slot, @Nullable Integer limit) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        requests.remove(player);
        if (!(player.pick(player.getBlockReach(), 1.0F, false) instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK || player.isSpectator()
                || !player.level().mayInteract(player, hit.getBlockPos())) {
            source.sendFailure(Component.translatable(MESSAGE + "target"));
            return 0;
        }

        var entity = player.level().getBlockEntity(hit.getBlockPos());
        Object target = entity instanceof IPartHost host ? host.selectPartWorld(hit.getLocation()).part : entity;
        if (!(target instanceof PatternContainer container) || getLimits(container) == null) {
            source.sendFailure(Component.translatable(MESSAGE + "target"));
            return 0;
        }

        requests.put(player, new Request(new WeakReference<>(container), slot, limit));
        source.sendSuccess(() -> Component.translatable(MESSAGE + "open"), false);
        return 1;
    }

    /** 仅在目标供应器的菜单成功打开后读写限额，使领地和交互权限与普通右键操作一致。 */
    @SubscribeEvent
    public static void onMenuOpen(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var request = requests.remove(player);
        if (request == null || player.isSpectator()
                || !(event.getContainer() instanceof AEBaseMenu menu)
                || !(menu.getTarget() instanceof PatternContainer container) || request.target().get() != container) {
            return;
        }
        var limits = getLimits(container);
        if (limits == null) return;
        var inventory = container.getTerminalPatternInventory();
        int slot = request.slot();
        if (slot > inventory.size()) {
            player.sendSystemMessage(Component.translatable(MESSAGE + "slot", slot, inventory.size()));
            return;
        }
        var details = PatternDetailsHelper.decodePattern(inventory.getStackInSlot(slot - 1), player.level());
        if (details == null) {
            player.sendSystemMessage(Component.translatable(MESSAGE + "empty", slot));
            return;
        }
        var definition = details.getDefinition();
        if (request.limit() != null) {
            limits.eap$setPatternSmartDoublingLimit(definition, request.limit());
        }
        int current = limits.eap$getPatternSmartDoublingLimit(definition);
        Component output = details.getPrimaryOutput().what().getDisplayName();
        player.sendSystemMessage(current == 0
                ? Component.translatable(MESSAGE + "inherit", slot, output)
                : Component.translatable(MESSAGE + "value", slot, output, current));
    }

    private static @Nullable ISmartDoublingHolder getLimits(PatternContainer container) {
        if (container instanceof PatternProviderLogicHost host && host.getLogic() instanceof ISmartDoublingHolder limits) {
            return limits;
        }
        if (ModCheckUtils.isLoaded(ModCheckUtils.MODID_AAE)) {
            return AdvancedAEPatternProviderCompat.getBatchLimits(container);
        }
        return null;
    }
}
