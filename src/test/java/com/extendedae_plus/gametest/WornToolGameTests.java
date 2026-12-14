package com.extendedae_plus.gametest;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.blockentity.crafting.IMolecularAssemblerSupportedPattern;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.crafting.pattern.AECraftingPattern;
import com.extendedae_plus.api.crafting.ScaledMolecularAssemblerPattern;
import com.extendedae_plus.content.matrix.HybridCoreBlockEntity;
import com.extendedae_plus.content.matrix.supermatrix.MatrixToolBatch;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixCluster;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixWallBlockEntity;
import com.extendedae_plus.init.ModBlocks;
import com.extendedae_plus.util.crafting.StrictMolecularAssemblerPattern;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GlobalTestReporter;
import net.minecraft.gametest.framework.JUnitLikeTestReporter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import javax.xml.parsers.ParserConfigurationException;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

@Mod("worn_tool_test")
@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public class WornToolGameTests {
    private static final String TEMPLATE = "bastion/mobs/empty";
    private static final String ESSENCE_RECIPE = "matc:prudentium_essence";
    private static final int TOOL_SLOT = 4;

    public WornToolGameTests() throws ParserConfigurationException {
        GlobalTestReporter.replaceWith(new JUnitLikeTestReporter(new File("worn-tool-results.xml")));
    }

    @GameTest(template = TEMPLATE)
    public static void reusesOneWornCrystal(GameTestHelper helper) {
        var crystal = item("matc:inferium_crystal");
        crystal.setHoverName(Component.literal("176"));
        var fixture = new MatrixRecipe(helper, ESSENCE_RECIPE, essenceGrid(crystal), true);
        fixture.seedStock(damaged(crystal, 7), 3);
        for (int craft = 1; craft <= 3; craft++) {
            int damage = 6 + craft;
            fixture.craft(damaged(crystal, damage), damaged(crystal, damage + 1));
            fixture.assertStock(damaged(crystal, damage + 1), 3 - craft, craft);
        }
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void usesCrystalThroughItsLastCraft(GameTestHelper helper) {
        var crystal = item("matc:inferium_crystal");
        var fixture = new MatrixRecipe(helper, ESSENCE_RECIPE, essenceGrid(crystal), true);
        int max = crystal.getMaxDamage();
        var penultimate = damaged(crystal, max - 1);
        var last = damaged(crystal, max);
        // MATC 1.6.0 经 Cucumber 7.0.16 在 Damage 超过上限时销毁水晶，等于上限时仍返还。
        require(ItemStack.matches(penultimate.getCraftingRemainingItem(), last)
                && last.getCraftingRemainingItem().isEmpty(), "MATC 水晶的实际损毁边界与测试前提不符");
        fixture.seedStock(penultimate, 3);
        fixture.craft(penultimate, last);
        fixture.assertStock(last, 2, 1);
        fixture.craft(last, ItemStack.EMPTY);
        fixture.assertStock(ItemStack.EMPTY, 1, 2);
        require(fixture.extract() == null, "水晶损毁后仍能取料");
        fixture.assertStock(ItemStack.EMPTY, 1, 2);
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void toolBatchStopsAtActualBreak(GameTestHelper helper) {
        var crystal = item("mysticalagriculture:infusion_crystal");
        var fixture = new MatrixRecipe(helper, "worn_tool_test:prudentium_essence", essenceGrid(crystal), true);
        fixture.seedStock(damaged(crystal, crystal.getMaxDamage() - 2), 10);
        require(fixture.assertBatch(10, 3, 3) == null, "水晶耗尽后仍登记了返还物");
        require(fixture.stock.list.get(AEItemKey.of(fixture.grid[1])) == 28, "水晶损毁后仍扣除了后续精华");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void toolBatchPreservesMultiStackDelivery(GameTestHelper helper) {
        var crystal = item("mysticalagriculture:infusion_crystal");
        var fixture = new MatrixRecipe(helper, "worn_tool_test:multi_output", essenceGrid(crystal), true);
        fixture.seedStock(damaged(crystal, 7), 20);
        require(AEItemKey.of(damaged(crystal, 27)).equals(fixture.assertBatch(40, 20, 80)),
                "库存只够 20 份时水晶的最终磨损值错误");
        require(contents(fixture.stock.list).isEmpty(), "实际扣料与可供执行的 20 份不符");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void toolBatchPreservesEnchantedCrystal(GameTestHelper helper) {
        var crystal = item("mysticalagriculture:infusion_crystal");
        crystal.enchant(Enchantments.UNBREAKING, 2);
        var fixture = new MatrixRecipe(helper, "worn_tool_test:prudentium_essence", essenceGrid(crystal), true);
        fixture.seedStock(damaged(crystal, 7), 10);
        var returned = fixture.assertBatch(10, 10, 10);
        require(returned != null, "耐久充足的附魔水晶未返还");
        int damage = returned.toStack().getDamageValue();
        require(damage >= 7 && damage <= 17 && returned.equals(AEItemKey.of(damaged(crystal, damage))),
                "附魔水晶的磨损超出十次使用范围或其他物品数据发生变化");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void matrixSharesSlotsAcrossRunningJobs(GameTestHelper helper) {
        var crystal = item("mysticalagriculture:infusion_crystal");
        var fixture = new MatrixRecipe(helper, "worn_tool_test:prudentium_essence", essenceGrid(crystal), true);
        var coalGrid = new ItemStack[9];
        Arrays.setAll(coalGrid, slot -> new ItemStack(Items.COAL));
        var coal = new MatrixRecipe(helper, "minecraft:coal_block", coalGrid, false);
        var matrix = fixture.matrix;
        fixture.seedStock(crystal, 1);
        require(matrix.pushPattern(fixture.strict, fixture.extract()), "矩阵未接受单份工具任务");
        coal.queueScaled(matrix, 500);
        matrix.tick(1);
        require(matrix.getAvailableExecutions() == 11, "运行中的 500 份普通合成和单份工具任务未占用 501 个槽位");

        fixture.seedStock(damaged(crystal, 12), 7);
        fixture.dispatchBatch(7, 7, 7);
        fixture.seedStock(damaged(crystal, 50), 10);
        fixture.dispatchBatch(10, 4, 4);
        require(matrix.getAvailableExecutions() == 0, "同一核心并发的两笔工具批未占满剩余 11 个槽位");
        fixture.seedStock(damaged(crystal, 80), 1);
        var refused = fixture.extract();
        var before = Arrays.stream(refused).map(WornToolGameTests::contents).toList();
        require(!matrix.pushPattern(fixture.strict, refused)
                && before.equals(Arrays.stream(refused).map(WornToolGameTests::contents).toList()), "满载矩阵仍接收或扣除了输入");
        coal.queueScaled(matrix, 512);
        matrix.tick(9);
        require(matrix.getAvailableExecutions() == 501, "普通合成完成后未正确释放槽位");
        matrix.tick(1);
        require(matrix.getAvailableExecutions() == 0, "已排队的普通任务未按剩余容量开工");
        matrix.tick(9);
        matrix.tick(1);
        require(fixture.stock.list.get(coal.output) == 1001, "工具批占用期间，普通队列第二批应交付 501 份");

        var host = matrix.getCore();
        var saved = host.saveWithoutMetadata();
        var entries = saved.getList("toolBatches", Tag.TAG_COMPOUND);
        require(entries.size() == 2, "同一核心的两笔工具批未独立保存");
        var legacy = saved.copy();
        legacy.remove("toolBatches");
        legacy.merge(entries.getCompound(0));
        var formerHost = new SuperAssemblerMatrixWallBlockEntity(host.getBlockPos(), host.getBlockState());
        formerHost.setLevel(fixture.level);
        formerHost.loadTag(legacy);
        require(formerHost.saveWithoutMetadata().getList("toolBatches", Tag.TAG_COMPOUND).size() == 1,
                "旧存档中的一笔工具批未完整迁移");
        var reformed = new SuperAssemblerMatrixCluster(host.getBlockPos(), host.getBlockPos().above());
        reformed.addPart(host);
        reformed.addPart(formerHost);
        reformed.addPart(matrix.getPatternCores().get(0));
        require(reformed.getAvailableExecutions() == 512 - 11 - 7, "结构重组后遗漏了非主核心保留的工具批");
        legacy.putLong("toolBatchReadyAt", fixture.level.getGameTime());
        formerHost.loadTag(legacy);
        require(reformed.getAvailableExecutions() == 512 - 11, "已到交付时间的旧工具批仍然占用并行");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void substitutionOffRequiresEncodedDamage(GameTestHelper helper) {
        var crystal = item("matc:inferium_crystal");
        var fixture = new MatrixRecipe(helper, ESSENCE_RECIPE, essenceGrid(crystal), false);
        fixture.assertRejected(damaged(crystal, 1), false);
        fixture.seedStock(crystal, 1);
        fixture.craft(crystal, damaged(crystal, 1));
        fixture.assertStock(damaged(crystal, 1), 0, 1);
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void rejectsOtherCrystalFromSameTag(GameTestHelper helper) {
        var fixture = new MatrixRecipe(helper, ESSENCE_RECIPE, essenceGrid(item("matc:inferium_crystal")), true);
        fixture.assertRejected(item("mysticalagriculture:master_infusion_crystal"), true);
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void rejectsDifferentNonDamageData(GameTestHelper helper) {
        var crystal = item("matc:inferium_crystal");
        var fixture = new MatrixRecipe(helper, ESSENCE_RECIPE, essenceGrid(crystal), true);
        var named = damaged(crystal, 7);
        named.setHoverName(Component.literal("other"));
        fixture.assertRejected(named, true);
        var tagged = crystal.copy();
        tagged.getOrCreateTag().putInt("CustomModelData", 176);
        fixture.assertRejected(tagged, true);
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void respectsRecipeVetoWithSubstitutionOn(GameTestHelper helper) {
        var crystal = item("matc:inferium_crystal");
        var fixture = new MatrixRecipe(helper, "worn_tool_test:undamaged_crystal", essenceGrid(crystal), true);
        fixture.assertRejected(damaged(crystal, 1), false);
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void repeatedCrystalSlotsRequireEncodedKey(GameTestHelper helper) {
        var crystal = item("matc:inferium_crystal");
        var exact = AEItemKey.of(crystal);
        var worn = AEItemKey.of(damaged(crystal, 7));
        var grid = new ItemStack[9];
        Arrays.fill(grid, ItemStack.EMPTY);
        grid[1] = crystal.copy();
        grid[TOOL_SLOT] = crystal;
        grid[7] = item("mysticalagriculture:inferium_essence");
        var fixture = new MatrixRecipe(helper, "worn_tool_test:asymmetric_crystals", grid, true);
        require(fixture.toolInput().getMultiplier() == 2, "AE2 未将同一水晶键的两格压缩为一个输入");
        require(fixture.raw.isItemValid(1, worn, fixture.level) && !fixture.raw.isItemValid(TOOL_SLOT, worn, fixture.level),
                "非对称配方应仅在第一个水晶格接受磨损");

        fixture.seedStock(worn, 1);
        var before = contents(fixture.stock.list);
        require(fixture.extract() == null, "同一压缩输入接受了一枚全新水晶和一枚磨损水晶");
        require(contents(fixture.stock.list).equals(before), "重复槽取料遭拒后未完整返还库存");
        require(!fixture.toolInput().isValid(worn, fixture.level), "重复槽的共享输入接受了磨损键");
        for (int slot : new int[] {1, TOOL_SLOT}) {
            require(!fixture.strict.isItemValid(slot, worn, fixture.level)
                    && fixture.strict.isItemValid(slot, exact, fixture.level), "重复水晶格未严格匹配编码键，槽位 " + slot);
        }

        fixture.stock.clear();
        fixture.seedStock(exact, 1);
        var inputs = fixture.extract();
        require(inputs != null && Arrays.stream(inputs).mapToLong(counter -> counter.get(exact)).sum() == 2,
                "AE2 未提取两枚精确匹配的水晶");
        fixture.dispatch(inputs);
        var returned = AEItemKey.of(damaged(crystal, 1));
        require(contents(fixture.stock.list).equals(Map.of(fixture.output, 1L, returned, 2L)),
                "重复槽的产物或两枚水晶的实际返还不符");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void rejectedDispatchPreservesInputCounters(GameTestHelper helper) {
        var crystal = item("matc:inferium_crystal");
        var exact = AEItemKey.of(crystal);
        var wrong = AEItemKey.of(Items.STICK);
        var fixture = new MatrixRecipe(helper, ESSENCE_RECIPE, essenceGrid(crystal), true);
        fixture.seedStock(exact, 1);
        var inputs = fixture.extract();
        require(inputs != null, "AE2 未提取有效的对照输入");
        var tools = Arrays.stream(inputs).filter(counter -> counter.get(exact) == 1).findFirst().orElseThrow();
        tools.remove(exact);
        tools.add(wrong, 1);
        var before = Arrays.stream(inputs).map(WornToolGameTests::contents).toList();
        require(!fixture.raw.isItemValid(TOOL_SLOT, wrong, fixture.level), "错误实物意外满足 MATC 配方");
        require(!fixture.matrix.pushPattern(fixture.strict, inputs), "矩阵接受了不满足配方的实际输入");
        var after = Arrays.stream(inputs).map(WornToolGameTests::contents).toList();
        require(after.equals(before), "矩阵拒单后扣除了调用方输入，接单前 " + before + "，拒单后 " + after);
        require(!fixture.matrix.tick(fixture.matrix.getStats().singleCraftTicks()) && fixture.stock.list.isEmpty(),
                "矩阵为被拒绝的输入保留了任务或产物");
        tools.remove(wrong);
        tools.add(exact, 1);
        fixture.dispatch(inputs);
        fixture.assertStock(damaged(crystal, 1), 0, 1);
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void preservesRawCapabilityDataOnWornCrystal(GameTestHelper helper) {
        var crystal = item("matc:inferium_crystal");
        var ordinary = AEItemKey.of(damaged(crystal, 7));
        var serialized = ordinary.toTag();
        var payload = new CompoundTag();
        payload.putInt("value", 176);
        var caps = serialized.getCompound("caps");
        caps.put("worn_tool_test:unknown", payload);
        serialized.put("caps", caps);
        var foreign = Objects.requireNonNull(AEItemKey.fromTag(serialized));
        require(!ordinary.equals(foreign) && foreign.toTag().equals(serialized),
                "AE2 未保留持久化库存键中的未知 capability");
        var fixture = new MatrixRecipe(helper, ESSENCE_RECIPE, essenceGrid(crystal), true);
        fixture.assertRejected(foreign, true);
        require(foreign.toTag().equals(serialized), "匹配过程修改了 AE2 库存键的原始数据");

        // AE2 从持久化数据读取键时区分缺省 caps 与显式空复合标签。
        var emptyData = ordinary.toTag();
        emptyData.put("caps", new CompoundTag());
        var emptyCaps = Objects.requireNonNull(AEItemKey.fromTag(emptyData));
        require(!ordinary.equals(emptyCaps) && emptyCaps.toTag().equals(emptyData), "AE2 未区分显式空 caps 与缺省 caps");
        fixture.assertRejected(emptyCaps, true);
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void ordinaryConsumedBowRequiresExactMatch(GameTestHelper helper) {
        var grid = new ItemStack[9];
        Arrays.setAll(grid, slot -> new ItemStack(Items.COBBLESTONE));
        grid[TOOL_SLOT] = new ItemStack(Items.BOW);
        grid[7] = new ItemStack(Items.REDSTONE);
        var fixture = new MatrixRecipe(helper, "minecraft:dispenser", grid, true);
        fixture.assertRejected(damaged(grid[TOOL_SLOT], 1), true);
        fixture.seedStock(grid[TOOL_SLOT], 1);
        fixture.craft(grid[TOOL_SLOT], ItemStack.EMPTY);
        fixture.assertStock(ItemStack.EMPTY, 0, 1);
        helper.succeed();
    }

    private static ItemStack[] essenceGrid(ItemStack crystal) {
        var grid = new ItemStack[9];
        Arrays.fill(grid, ItemStack.EMPTY);
        for (int slot : new int[] {1, 3, 5, 7}) {
            grid[slot] = item("mysticalagriculture:inferium_essence");
        }
        grid[TOOL_SLOT] = crystal;
        return grid;
    }

    private static ItemStack item(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id)).orElseThrow());
    }

    private static ItemStack damaged(ItemStack template, int damage) {
        var stack = template.copy();
        stack.setDamageValue(damage);
        return stack;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    private static Map<AEKey, Long> contents(KeyCounter counter) {
        var result = new HashMap<AEKey, Long>();
        for (var entry : counter) {
            if (entry.getLongValue() != 0) {
                result.put(entry.getKey(), entry.getLongValue());
            }
        }
        return result;
    }

    private static class MatrixRecipe {
        private final ServerLevel level;
        private final ItemStack[] grid;
        private final AECraftingPattern raw;
        private final IMolecularAssemblerSupportedPattern strict;
        private final SuperAssemblerMatrixCluster matrix;
        private final ListCraftingInventory stock = new ListCraftingInventory(key -> {});
        private final AEItemKey output;

        MatrixRecipe(GameTestHelper helper, String id, ItemStack[] grid, boolean substitutes) {
            this.level = helper.getLevel();
            this.grid = grid;
            var recipe = (CraftingRecipe) level.getRecipeManager().byKey(ResourceLocation.parse(id))
                    .orElseThrow(() -> new IllegalStateException("GameTest 世界缺少配方 " + id));
            var result = recipe.getResultItem(level.registryAccess());
            if (id.equals(ESSENCE_RECIPE)) {
                require(ItemStack.matches(result, item("mysticalagriculture:prudentium_essence")), "MATC 配方产物错误");
            }
            output = Objects.requireNonNull(AEItemKey.of(result));
            var encoded = PatternDetailsHelper.encodeCraftingPattern(recipe, grid, result, substitutes, false);
            raw = (AECraftingPattern) PatternDetailsHelper.decodePattern(encoded, level);
            require(raw != null && raw.canSubstitute() == substitutes, "AE2 未按指定的替代开关解码样板");

            var pos = helper.absolutePos(BlockPos.ZERO);
            // 将矩阵的网络输出接回同一 AE2 合成库存，以便逐次核实矩阵实际送出的物品和数量。
            var wall = new SuperAssemblerMatrixWallBlockEntity(pos, ModBlocks.SUPER_ASSEMBLER_MATRIX_WALL.get().defaultBlockState()) {
                @Override
                public long insertToNetwork(AEKey key, long amount) {
                    stock.insert(key, amount, Actionable.MODULATE);
                    return amount;
                }
            };
            var patternCore = new HybridCoreBlockEntity(pos.above(), ModBlocks.ASSEMBLER_MATRIX_HYBRID_PLUS.get().defaultBlockState());
            wall.setLevel(level);
            patternCore.setLevel(level);
            matrix = new SuperAssemblerMatrixCluster(pos, pos.above());
            matrix.addPart(wall);
            matrix.addPart(patternCore);
            patternCore.getPatternInventory().setItemDirect(0, encoded);
            var patterns = matrix.getAvailablePatterns();
            require(patterns.size() == 1 && patterns.get(0) instanceof StrictMolecularAssemblerPattern,
                    "矩阵未发布编码样板对应的严格样板");
            strict = (IMolecularAssemblerSupportedPattern) patterns.get(0);
        }

        void seedStock(ItemStack tool, int crafts) {
            seedStock(AEItemKey.of(tool), crafts);
        }

        void seedStock(AEItemKey tool, int crafts) {
            for (int slot = 0; slot < grid.length; slot++) {
                if (slot != TOOL_SLOT && !grid[slot].isEmpty()) {
                    stock.insert(AEItemKey.of(grid[slot]), crafts, Actionable.MODULATE);
                }
            }
            stock.insert(tool, 1, Actionable.MODULATE);
        }

        void assertStock(ItemStack tool, int remainingCrafts, int productCount) {
            var expected = new KeyCounter();
            for (int slot = 0; slot < grid.length; slot++) {
                if (slot != TOOL_SLOT && !grid[slot].isEmpty()) {
                    expected.add(AEItemKey.of(grid[slot]), remainingCrafts);
                }
            }
            if (!tool.isEmpty()) {
                expected.add(AEItemKey.of(tool), 1);
            }
            expected.add(output, productCount);
            var actual = contents(stock.list);
            require(actual.equals(contents(expected)), "矩阵返还后的库存错误，预计 " + contents(expected) + "，实际 " + actual);
        }

        KeyCounter[] extract() {
            return CraftingCpuHelper.extractPatternInputs(strict, stock, level, new KeyCounter(), new KeyCounter());
        }

        void queueScaled(SuperAssemblerMatrixCluster target, int crafts) {
            stock.insert(AEItemKey.of(grid[0]), 9L * crafts, Actionable.MODULATE);
            var scaled = new ScaledMolecularAssemblerPattern(strict, crafts);
            var inputs = CraftingCpuHelper.extractPatternInputs(scaled, stock, level, new KeyCounter(), new KeyCounter());
            require(inputs != null && target.pushPattern(scaled, inputs), "矩阵未接收倍率样板");
        }

        @Nullable AEItemKey dispatchBatch(int requested, int expectedCrafts, int outputCount) {
            var outputs = new KeyCounter();
            var remainders = new KeyCounter();
            var inputs = CraftingCpuHelper.extractPatternInputs(strict, stock, level, outputs, remainders);
            require(inputs != null, "CPU 未能提取批次的第一份材料");
            remainders.set(AEItemKey.of(Items.STICK), 0);
            var offer = MatrixToolBatch.offer((StrictMolecularAssemblerPattern) strict, inputs, stock,
                    outputs, remainders, requested, Map.of(strict, (long) requested), Long::longValue, output);
            require(offer != null, "批次未能识别实际使用的水晶");
            var host = matrix.getCore();
            host.setCore(true);
            host.eap$setSuperMatrixCluster(matrix);
            int accepted = host.pushWithToolBatch(offer, () -> host.pushPattern(strict, inputs));
            require(accepted == expectedCrafts && Arrays.stream(inputs).allMatch(KeyCounter::isEmpty),
                    "发配的逻辑份数或首份材料的扣除结果错误");
            require(contents(outputs).equals(Map.of(output, (long) outputCount)), "CPU 登记的批次产物总量错误");
            var finalKey = remainders.getFirstKey(AEItemKey.class);
            require(contents(remainders).equals(finalKey == null ? Map.of() : Map.of(finalKey, 1L)),
                    "CPU 登记了多余的水晶或其他返还物");
            return finalKey;
        }

        @Nullable AEItemKey assertBatch(int requested, int expectedCrafts, int outputCount) {
            var finalKey = dispatchBatch(requested, expectedCrafts, outputCount);
            var host = matrix.getCore();
            var saved = host.saveWithoutMetadata();
            var restored = new SuperAssemblerMatrixWallBlockEntity(host.getBlockPos(), host.getBlockState());
            restored.loadTag(saved);
            var pending = restored.saveWithoutMetadata().getList("toolBatches", Tag.TAG_COMPOUND)
                    .getCompound(0).getList("toolBatchReturns", Tag.TAG_COMPOUND);
            require(new GenericStack(output, outputCount).equals(GenericStack.readTag(pending.getCompound(1))),
                    "存档恢复后待交付的产物数量错误");
            var drops = new ArrayList<ItemStack>();
            restored.addAdditionalDrops(level, host.getBlockPos(), drops);
            var dropped = new KeyCounter();
            for (var stack : drops) dropped.add(AEItemKey.of(stack), stack.getCount());
            var expected = new KeyCounter();
            expected.add(output, outputCount);
            if (finalKey != null) expected.add(finalKey, 1);
            require(contents(dropped).equals(contents(expected)), "拆除恢复后的核心未能返还全部物品");
            restored.clearContent();
            drops.clear();
            restored.addAdditionalDrops(level, host.getBlockPos(), drops);
            require(drops.isEmpty(), "清空后的核心重复交付了物品");
            return finalKey;
        }

        void assertRejected(ItemStack candidate, boolean rawAccepts) {
            assertRejected(AEItemKey.of(candidate), rawAccepts);
        }

        void assertRejected(AEItemKey key, boolean rawAccepts) {
            require(raw.isItemValid(TOOL_SLOT, key, level) == rawAccepts, "原始 AE2 配方的对照结果错误：" + key);
            require(!toolInput().isValid(key, level), "严格样板输入接受了 " + key.toTag());
            require(!strict.isItemValid(TOOL_SLOT, key, level), "严格样板工具格接受了 " + key);
            seedStock(key, 1);
            var before = contents(stock.list);
            require(extract() == null, "AE2 错误提取了 " + key);
            require(contents(stock.list).equals(before), "取料遭拒后，AE2 未完整返还输入");
            stock.clear();
        }

        private IPatternDetails.IInput toolInput() {
            var encoded = AEItemKey.of(grid[TOOL_SLOT]);
            return Arrays.stream(strict.getInputs())
                    .filter(input -> encoded.matches(input.getPossibleInputs()[0])).findFirst().orElseThrow();
        }

        void craft(ItemStack currentTool, ItemStack remainder) {
            var current = AEItemKey.of(currentTool);
            var outputs = new KeyCounter();
            var containers = new KeyCounter();
            var inputs = CraftingCpuHelper.extractPatternInputs(strict, stock, level, outputs, containers);
            require(inputs != null, "AE2 无法从库存提取 " + current);
            require(strict.isItemValid(TOOL_SLOT, current, level), "严格样板工具格拒绝了 " + current);
            require(!strict.isItemValid(1, current, level), "非工具格接受了 " + current);
            require(Arrays.stream(inputs).mapToLong(counter -> counter.get(current)).sum() == 1, "AE2 提取的工具与库存不符");
            require(contents(outputs).equals(Map.of(output, 1L)), "AE2 预计产物错误：" + contents(outputs));
            var expected = remainder.isEmpty() ? Map.of() : Map.of(AEItemKey.of(remainder), 1L);
            require(contents(containers).equals(expected), "AE2 预计返还错误：" + contents(containers));
            dispatch(inputs);
        }

        void dispatch(KeyCounter[] inputs) {
            require(matrix.pushPattern(strict, inputs), "矩阵未接受 AE2 提取的输入");
            require(Arrays.stream(inputs).allMatch(KeyCounter::isEmpty), "矩阵接单后仍有未消费的输入");
            matrix.tick(matrix.getStats().singleCraftTicks());
            matrix.tick(1);
        }
    }
}
