package com.extendedae_plus.client;

import appeng.api.stacks.GenericStack;
import appeng.client.gui.me.common.MEStorageScreen;
import com.extendedae_plus.compat.emi.EmiHelper;
import com.extendedae_plus.init.ModNetwork;
import com.extendedae_plus.integration.jei.JeiRuntimeProxy;
import com.extendedae_plus.mixin.ae2.accessor.MEStorageScreenAccessor;
import com.extendedae_plus.mixin.extendedae.accessor.GuiExPatternTerminalAccessor;
import com.extendedae_plus.network.PullFromJeiOrCraftC2SPacket;
import com.extendedae_plus.network.crafting.OpenCraftFromJeiC2SPacket;
import com.extendedae_plus.util.ModCheckUtils;
import com.glodblock.github.extendedae.client.gui.GuiExPatternTerminal;
import com.mojang.blaze3d.platform.InputConstants;
import mezz.jei.api.ingredients.ITypedIngredient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.settings.KeyModifier;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.lwjgl.glfw.GLFW;

import java.util.Optional;

public final class InputEvents {
    private InputEvents() {}

    /** EMI 路径：按下阶段已处理过动作键时，跳过松开阶段的重复发送。 */
    private static boolean emiActionPressHandled;
    private static int emiSearchPressedButton = -1;

    @SubscribeEvent
    public static void onMouseButtonPre(ScreenEvent.MouseButtonPressed.Pre event) {
        // 按查看器来源分派：对应模组的代码只在已安装该模组时执行，
        // 避免另一模组的类在缺失时被加载/校验而触发 NoClassDefFoundError。
        if (ModCheckUtils.isLoaded(ModCheckUtils.MODID_EMI)) {
            if (handleEmiMouseSearchPress(event.getScreen(), event.getButton(), event.getMouseX(), event.getMouseY())) {
                event.setCanceled(true);
                return;
            }
            onMouseEmi(event);
            return;
        }
        if (!ModCheckUtils.isJeiIntegrationEnabled()) {
            return;
        }
        if (handleJeiInput(event.getScreen(), InputConstants.Type.MOUSE.getOrCreate(event.getButton()),
                event.getMouseX(), event.getMouseY())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onMouseButtonReleasedPre(ScreenEvent.MouseButtonReleased.Pre event) {
        if (!ModCheckUtils.isLoaded(ModCheckUtils.MODID_EMI)) {
            return;
        }

        if (emiSearchPressedButton == event.getButton()) {
            emiSearchPressedButton = -1;
            event.setCanceled(true);
            return;
        }
        if (tryEmiMouseSearch(event.getScreen(), event.getButton(), event.getMouseX(), event.getMouseY())) {
            event.setCanceled(true);
            return;
        }

        // EMI 对侧边栏栈的"按下"会在 GLFW 层消费掉（本监听器收不到），
        // 但无绑定的按键会放行"松开"；因此中键下单 / Shift+左键拉取在此补一次处理。
        // 按下阶段若已发送（非 EMI 区域），由标志位跳过。
        boolean isMiddle = event.getButton() == GLFW.GLFW_MOUSE_BUTTON_MIDDLE;
        boolean isShiftLeft = event.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT && Screen.hasShiftDown();
        if (!isMiddle && !isShiftLeft) return;
        if (emiActionPressHandled) {
            emiActionPressHandled = false;
            return;
        }
        GenericStack stack = EmiHelper.getSidebarGenericStackUnderMouse(event.getMouseX(), event.getMouseY());
        if (stack == null) return;
        sendViewerAction(isMiddle, stack);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onKeyPressedPre(ScreenEvent.KeyPressed.Pre event) {
        var screen = event.getScreen();
        if (ModCheckUtils.isLoaded(ModCheckUtils.MODID_EMI)) {
            if (supportsSearch(screen) && matchesSearch(InputConstants.getKey(event.getKeyCode(), event.getScanCode()))) {
                onKeyEmi(event, screen);
            }
        } else if (ModCheckUtils.isJeiIntegrationEnabled()) {
            var minecraft = Minecraft.getInstance();
            var window = minecraft.getWindow();
            double mouseX = minecraft.mouseHandler.xpos() * window.getGuiScaledWidth() / window.getScreenWidth();
            double mouseY = minecraft.mouseHandler.ypos() * window.getGuiScaledHeight() / window.getScreenHeight();
            if (handleJeiInput(screen, InputConstants.getKey(event.getKeyCode(), event.getScanCode()), mouseX, mouseY)) {
                event.setCanceled(true);
            }
        }
    }

    public static boolean supportsSearch(Screen screen) {
        return screen instanceof MEStorageScreen<?> || screen instanceof GuiExPatternTerminal<?>;
    }

    // ---- EMI 路径（仅在 emi 已加载时调用） ----

    private static void onMouseEmi(ScreenEvent.MouseButtonPressed.Pre event) {
        // Shift + 左键：拉取或下单。严格查找（仅 EMI 侧边栏/provider 区域），
        // 避免劫持背包等普通槽位的点击；侧边栏栈上该操作由 EMI 原生占用（craftAll），自动让位。
        if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT && Screen.hasShiftDown()) {
            GenericStack stack = EmiHelper.getSidebarGenericStackUnderMouse(event.getMouseX(), event.getMouseY());
            if (stack != null) {
                emiActionPressHandled = true;
                ModNetwork.CHANNEL.sendToServer(new PullFromJeiOrCraftC2SPacket(stack));
                event.setCanceled(true);
                return;
            }
        }

        // 中键：打开 AE 下单界面。EMI 源码中不存在中键绑定，接管零冲突；
        // 默认 cheatMode=CREATIVE 不做检查，避免创造模式误判跳过。
        // 经 EmiStack 转换而非物品栈：Mekanism 化学品等自定义键无法表示为物品，
        // 物品路径会在 GenericStack.fromItemStack 处整体丢弃。
        if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
            GenericStack stack = EmiHelper.getSidebarGenericStackUnderMouse(event.getMouseX(), event.getMouseY());
            if (stack == null) return;
            emiActionPressHandled = true;
            sendViewerAction(true, stack);
            event.setCanceled(true);
        }
    }

    private static void onKeyEmi(ScreenEvent.KeyPressed.Pre event, Screen screen) {
        String searchText = EmiHelper.getIngredientSearchTextUnderMouse(Screen.hasAltDown());
        if (!searchText.isEmpty() && fillSearch(screen, searchText)) event.setCanceled(true);
    }

    private static boolean tryEmiMouseSearch(Screen screen, int button, double mouseX, double mouseY) {
        if (!supportsSearch(screen) || !matchesSearch(InputConstants.Type.MOUSE.getOrCreate(button))) return false;
        String searchText = EmiHelper.getIngredientSearchTextUnderMouse(Screen.hasAltDown(), mouseX, mouseY);
        return !searchText.isEmpty() && fillSearch(screen, searchText);
    }

    public static boolean handleEmiMouseSearchPress(Screen screen, int button, double mouseX, double mouseY) {
        if (emiSearchPressedButton == button) emiSearchPressedButton = -1;
        if (!tryEmiMouseSearch(screen, button, mouseX, mouseY)) return false;
        emiSearchPressedButton = button;
        return true;
    }

    // ---- JEI 路径（仅在 jei 已加载时调用） ----

    private static boolean handleJeiInput(Screen screen, InputConstants.Key input, double mouseX, double mouseY) {
        boolean pull = ModKeybindings.JEI_PULL_KEY.isActiveAndMatches(input);
        boolean craft = ModKeybindings.JEI_CRAFT_KEY.isActiveAndMatches(input);
        boolean search = supportsSearch(screen) && matchesSearch(input);
        if (!pull && !craft && !search) return false;

        Optional<ITypedIngredient<?>> hovered = JeiRuntimeProxy.getIngredientUnderMouse(mouseX, mouseY);
        if (hovered.isEmpty()) hovered = JeiRuntimeProxy.getIngredientUnderMouse();
        if (hovered.isEmpty()) return false;
        var ingredient = hovered.get();
        if ((pull || craft) && !JeiRuntimeProxy.isJeiCheatModeEnabled()) {
            GenericStack stack = JeiRuntimeProxy.toGenericStack(ingredient);
            if (stack != null) {
                sendViewerAction(!pull, stack);
                return true;
            }
        }
        if (!search) return false;
        String name = JeiRuntimeProxy.getTypedIngredientSearchText(ingredient, Screen.hasAltDown());
        return name != null && !name.isEmpty() && fillSearch(screen, name);
    }

    private static boolean matchesSearch(InputConstants.Key input) {
        var binding = ModKeybindings.FILL_SEARCH_KEY;
        return !binding.isUnbound() && binding.getKey().equals(input) && binding.getKeyConflictContext().isActive()
                && (binding.getKeyModifier() == KeyModifier.NONE || binding.isActiveAndMatches(input));
    }

    // ---- 共享逻辑 ----

    /** 中键=打开下单界面，其余（Shift+左键）=拉取或下单。 */
    private static void sendViewerAction(boolean openCraft, GenericStack stack) {
        if (openCraft) {
            ModNetwork.CHANNEL.sendToServer(new OpenCraftFromJeiC2SPacket(stack));
        } else {
            ModNetwork.CHANNEL.sendToServer(new PullFromJeiOrCraftC2SPacket(stack));
        }
    }

    private static boolean fillSearch(Screen screen, String name) {
        if (name == null || name.isEmpty()) return false;
        if (screen instanceof MEStorageScreen<?> me) {
            try {
                MEStorageScreenAccessor acc = (MEStorageScreenAccessor) me;
                acc.eap$getSearchField().setValue(name);
                acc.eap$setSearchText(name);
                return true;
            } catch (Throwable ignored) {
            }
        } else if (screen instanceof GuiExPatternTerminal<?> gpt) {
            try {
                GuiExPatternTerminalAccessor acc = (GuiExPatternTerminalAccessor) gpt;
                acc.getSearchOutField().setValue(name);
                return true;
            } catch (Throwable ignored) {
            }
        }
        return false;
    }
}
