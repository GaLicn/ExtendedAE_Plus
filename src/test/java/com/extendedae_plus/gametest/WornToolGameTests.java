package com.extendedae_plus.gametest;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.IStorageProvider;
import appeng.api.storage.StorageCells;
import appeng.blockentity.crafting.IMolecularAssemblerSupportedPattern;
import appeng.core.definitions.AEItems;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.crafting.pattern.AECraftingPattern;
import com.extendedae_plus.api.crafting.ScaledMolecularAssemblerPattern;
import com.extendedae_plus.content.matrix.HybridCoreBlockEntity;
import com.extendedae_plus.content.matrix.supermatrix.MatrixToolBatch;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixCluster;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixFrameBlockEntity;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixWallBlockEntity;
import com.extendedae_plus.init.ModBlocks;
import com.extendedae_plus.util.crafting.StrictMolecularAssemblerPattern;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import static appeng.api.config.Actionable.MODULATE;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public class WornToolGameTests {
    private static final String TEMPLATE = "bastion/mobs/empty";
    private static final int TOOL_SLOT = 4;
    private static final String RECIPE = "matc:prudentium_essence";
    private static final String DAMAGE_RECIPE = "eap_issue176:crystal_damage";

    @GameTest(template = TEMPLATE)
    public static void matcCrystalCraftsUntilItBreaks(GameTestHelper test) {
        var level = test.getLevel();
        var crystal = item("matc:inferium_crystal").getDefaultInstance();
        var essence = AEItemKey.of(item("mysticalagriculture:inferium_essence"));
        var product = AEItemKey.of(item("mysticalagriculture:prudentium_essence"));
        var encoded = encode(level, RECIPE, crystalGrid(crystal), true);
        var pos = test.absolutePos(BlockPos.ZERO);
        var frame = new SuperAssemblerMatrixFrameBlockEntity(pos, ModBlocks.SUPER_ASSEMBLER_MATRIX_FRAME.get().defaultBlockState());
        var hybrid = new HybridCoreBlockEntity(pos.above(), ModBlocks.ASSEMBLER_MATRIX_HYBRID_PLUS.get().defaultBlockState());
        frame.setLevel(level);
        hybrid.setLevel(level);
        var cluster = SuperAssemblerMatrixCluster.ultimate(pos, pos.above());
        cluster.addPart(frame);
        cluster.addPart(hybrid);
        cluster.done();
        var node = frame.getMainNode();
        node.create(level, pos);
        try {
            var storage = Objects.requireNonNull(node.getGrid()).getStorageService();
            var cell = Objects.requireNonNull(StorageCells.getCellInventory(AEItems.ITEM_CELL_1K.stack(), null));
            IStorageProvider provider = mounts -> mounts.mount(cell);
            storage.addGlobalStorageProvider(provider);
            try {
                test.assertTrue(frame.getExposedPatternItemHandler(null).insertItem(0, encoded, false).isEmpty(),
                        "Matrix did not accept the encoded MATC pattern");
                var patterns = frame.getAvailablePatterns();
                test.assertTrue(patterns.size() == 1 && patterns.getFirst() instanceof StrictMolecularAssemblerPattern,
                        "Matrix did not publish exactly one strict pattern");
                var pattern = (StrictMolecularAssemblerPattern) patterns.getFirst();
                test.assertFalse(pattern.eap$allowScaling(), "Returning crystal was eligible for batch scaling");
                var network = storage.getInventory();
                var cpu = new ListCraftingInventory(key -> {});
                int max = crystal.getMaxDamage();
                int crafts = 3;
                test.assertTrue(max > crafts, "MATC crystal must start worn and retain three uses");
                cpu.insert(essence, 4L * (crafts + 1), MODULATE);
                cpu.insert(key(damaged(crystal, max - crafts)), 1, MODULATE);
                for (int step = 1; step <= crafts; step++) {
                    int damage = max - crafts + step - 1;
                    var current = key(damaged(crystal, damage));
                    var outputs = new KeyCounter();
                    var returns = new KeyCounter();
                    var inputs = CraftingCpuHelper.extractPatternInputs(pattern, cpu, level, outputs, returns);
                    test.assertTrue(inputs != null, "AE2 CPU could not extract the only crystal at damage " + damage);
                    test.assertTrue(Arrays.stream(inputs).mapToLong(slot -> slot.get(current)).sum() == 1,
                            "CPU did not dispatch exactly one crystal at damage " + damage);
                    test.assertTrue(outputs.size() == 1 && outputs.get(product) == 1, "CPU predicted the wrong product");
                    test.assertTrue(cpu.list.size() == 1 && cpu.list.get(essence) == 4L * (crafts + 1 - step),
                            "CPU consumed the wrong ingredients at craft " + step);
                    test.assertTrue(frame.pushPattern(pattern, inputs), "Matrix rejected craft " + step);
                    cluster.tick(cluster.getStats().singleCraftTicks());
                    cluster.tick(1);

                    var stored = network.getAvailableStacks();
                    test.assertTrue(stored.get(product) == step, "Wrong number of Prudentium essence after craft " + step);
                    if (step < crafts) {
                        var next = key(damaged(crystal, damage + 1));
                        test.assertTrue(returns.size() == 1 && returns.get(next) == 1, "Wrong CPU remainder at damage " + damage);
                        test.assertTrue(stored.size() == 2 && stored.get(next) == 1, "Wrong matrix remainder at damage " + damage);
                        // 下一轮仅接收从实际 ME 网络取回的返还物，缺失或错误的耐久值会使取料失败。
                        long extracted = network.extract(next, 1, MODULATE, IActionSource.empty());
                        test.assertTrue(extracted == 1, "Could not retrieve the returned crystal from ME storage");
                        cpu.insert(next, extracted, MODULATE);
                    } else {
                        test.assertTrue(returns.isEmpty() && stored.size() == 1, "The final use returned a broken crystal");
                    }
                }
                test.assertTrue(CraftingCpuHelper.extractPatternInputs(pattern, cpu, level, new KeyCounter(), new KeyCounter()) == null,
                        "AE2 started a fourth craft after the only crystal broke");
                test.assertTrue(cpu.list.size() == 1 && cpu.list.get(essence) == 4, "Failed fourth extraction lost ingredients");
            } finally {
                storage.removeGlobalStorageProvider(provider);
            }
        } finally {
            node.destroy();
        }
        test.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void disablingSubstitutionRequiresEncodedDamage(GameTestHelper test) {
        var crystal = item("matc:inferium_crystal").getDefaultInstance();
        var grid = crystalGrid(crystal);
        checkCandidate(test, RECIPE, grid, false, crystal, true, true);
        checkCandidate(test, RECIPE, grid, false, damaged(crystal, 1), false, false);
        test.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void otherCrystalInRecipeTagIsRejected(GameTestHelper test) {
        var grid = crystalGrid(item("matc:inferium_crystal").getDefaultInstance());
        var other = item("mysticalagriculture:master_infusion_crystal").getDefaultInstance();
        checkCandidate(test, RECIPE, grid, true, other, true, false);
        test.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void onlyDamageMayDiffer(GameTestHelper test) {
        var crystal = item("matc:inferium_crystal").getDefaultInstance();
        crystal.set(DataComponents.CUSTOM_NAME, Component.literal("encoded"));
        var grid = crystalGrid(crystal);
        var worn = damaged(crystal, 2);
        checkCandidate(test, RECIPE, grid, true, worn, true, true);
        var renamed = worn.copy();
        renamed.set(DataComponents.CUSTOM_NAME, Component.literal("different"));
        checkCandidate(test, RECIPE, grid, true, renamed, true, false);
        var marked = worn.copy();
        var data = new CompoundTag();
        data.putInt("marker", 176);
        marked.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        checkCandidate(test, RECIPE, grid, true, marked, true, false);
        test.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void consumedBowRequiresExactDamage(GameTestHelper test) {
        var grid = new ItemStack[9];
        Arrays.setAll(grid, slot -> new ItemStack(Items.COBBLESTONE));
        var bow = new ItemStack(Items.BOW);
        grid[TOOL_SLOT] = bow;
        grid[7] = new ItemStack(Items.REDSTONE);
        checkCandidate(test, "minecraft:dispenser", grid, true, bow, true, true);
        checkCandidate(test, "minecraft:dispenser", grid, true, damaged(bow, 1), true, false);
        test.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void allowedDamageThenForbiddenDamage(GameTestHelper test) {
        checkDamageOrder(test, 2, 3);
    }

    @GameTest(template = TEMPLATE)
    public static void forbiddenDamageThenAllowedDamage(GameTestHelper test) {
        checkDamageOrder(test, 3, 2);
    }

    private static void checkDamageOrder(GameTestHelper test, int first, int second) {
        var level = test.getLevel();
        var crystal = item("matc:inferium_crystal").getDefaultInstance();
        var encoded = encode(level, DAMAGE_RECIPE, crystalGrid(crystal), true);
        var raw = new AECraftingPattern(key(encoded), level);
        var strict = StrictMolecularAssemblerPattern.wrap(raw);
        var input = inputFor(strict, key(crystal));
        var recipe = craftingRecipe(level, DAMAGE_RECIPE).value();
        for (int damage : new int[]{first, second}) {
            var candidate = damaged(crystal, damage);
            var offered = key(candidate);
            boolean expected = damage == 2;
            var grid = CraftingInput.of(3, 3, Arrays.asList(crystalGrid(candidate)));
            test.assertTrue(recipe.matches(grid, level) == expected, "Wrong component recipe fixture at damage " + damage);
            test.assertTrue(raw.isItemValid(TOOL_SLOT, offered, level) == expected,
                    "AE2 reused a slot result for a different damage value; order " + first + " -> " + second + ", damage " + damage);
            test.assertTrue(input.isValid(offered, level) == expected, "Wrong strict CPU input at damage " + damage);
            test.assertTrue(strict.isItemValid(TOOL_SLOT, offered, level) == expected, "Wrong strict slot at damage " + damage);
        }
        test.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void repeatedCrystalRequiresTwoExactInputs(GameTestHelper test) {
        var level = test.getLevel();
        var crystal = item("matc:inferium_crystal").getDefaultInstance();
        var essence = item("mysticalagriculture:inferium_essence");
        var primary = key(crystal);
        var worn = key(damaged(crystal, 2));
        var grid = new ItemStack[] { crystal, new ItemStack(essence), crystal, new ItemStack(essence),
                ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY };
        var encoded = encode(level, "eap_issue176:two_crystals", grid, true);
        var raw = new AECraftingPattern(key(encoded), level);
        test.assertTrue(raw.isItemValid(0, worn, level) && !raw.isItemValid(2, worn, level),
                "The two crystal slots must have distinct recipe constraints");
        var strict = StrictMolecularAssemblerPattern.wrap(raw);
        var input = inputFor(strict, primary);
        test.assertTrue(input.getMultiplier() == 2 && input.isValid(primary, level) && !input.isValid(worn, level),
                "The condensed two-crystal input must require two exact copies");
        for (int slot : new int[]{0, 2}) {
            test.assertTrue(strict.isItemValid(slot, primary, level) && !strict.isItemValid(slot, worn, level),
                    "Wrong repeated-crystal policy at slot " + slot);
        }
        var cpu = new ListCraftingInventory(key -> {});
        cpu.insert(primary, 1, MODULATE);
        cpu.insert(worn, 1, MODULATE);
        cpu.insert(AEItemKey.of(essence), 2, MODULATE);
        test.assertTrue(CraftingCpuHelper.extractPatternInputs(strict, cpu, level, new KeyCounter(), new KeyCounter()) == null,
                "CPU dispatched a worn substitute for a repeated crystal");
        test.assertTrue(cpu.list.get(primary) == 1 && cpu.list.get(worn) == 1 && cpu.list.get(AEItemKey.of(essence)) == 2,
                "Rejected repeated-crystal extraction lost ingredients");
        cpu.insert(primary, 1, MODULATE);
        test.assertTrue(CraftingCpuHelper.extractPatternInputs(strict, cpu, level, new KeyCounter(), new KeyCounter()) != null,
                "CPU rejected two exact crystals");
        test.assertTrue(cpu.list.size() == 1 && cpu.list.get(worn) == 1, "CPU consumed the wrong crystal");
        test.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void matrixRejectionPreservesEveryInputCounter(GameTestHelper test) {
        var level = test.getLevel();
        var crystal = item("matc:inferium_crystal").getDefaultInstance();
        var valid = key(damaged(crystal, 2));
        var invalid = key(damaged(crystal, 3));
        var essence = AEItemKey.of(item("mysticalagriculture:inferium_essence"));
        var encoded = encode(level, DAMAGE_RECIPE, crystalGrid(crystal), true);
        var strict = StrictMolecularAssemblerPattern.wrap(new AECraftingPattern(key(encoded), level));
        var cpu = new ListCraftingInventory(key -> {});
        cpu.insert(valid, 1, MODULATE);
        cpu.insert(essence, 4, MODULATE);
        var inputs = Objects.requireNonNull(CraftingCpuHelper.extractPatternInputs(strict, cpu, level, new KeyCounter(), new KeyCounter()));
        var tools = Arrays.stream(inputs).filter(counter -> counter.get(valid) == 1).findFirst().orElseThrow();
        var materials = Arrays.stream(inputs).filter(counter -> counter.get(essence) == 4).findFirst().orElseThrow();
        tools.clear();
        tools.add(invalid, 1);

        var pos = test.absolutePos(BlockPos.ZERO);
        var frame = new SuperAssemblerMatrixFrameBlockEntity(pos, ModBlocks.SUPER_ASSEMBLER_MATRIX_FRAME.get().defaultBlockState());
        frame.setLevel(level);
        var cluster = SuperAssemblerMatrixCluster.ultimate(pos, pos);
        cluster.addPart(frame);
        cluster.done();
        test.assertFalse(frame.pushPattern(strict, inputs), "Matrix accepted damage 3 against the component recipe");
        test.assertTrue(tools.size() == 1 && tools.get(invalid) == 1, "Rejected dispatch consumed the tool counter");
        test.assertTrue(materials.size() == 1 && materials.get(essence) == 4, "Rejected dispatch consumed the essence counter");
        test.assertTrue(cluster.getConcurrentExecutions() == 0, "Rejected dispatch queued matrix work");
        tools.clear();
        tools.add(valid, 1);
        test.assertTrue(frame.pushPattern(strict, inputs), "Retry with damage 2 did not dispatch");
        test.assertTrue(tools.isEmpty() && materials.isEmpty(), "Successful retry left dispatch counters populated");
        test.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void toolBatchStopsAtActualBreak(GameTestHelper helper) {
        var crystal = item("mysticalagriculture:infusion_crystal").getDefaultInstance();
        var fixture = new BatchRecipe(helper, "eap_issue176:prudentium_essence", crystalGrid(crystal), true);
        fixture.seedStock(damaged(crystal, crystal.getMaxDamage() - 2), 10);
        require(fixture.assertBatch(10, 3, 3) == null, "水晶耗尽后仍登记了返还物");
        require(fixture.stock.list.get(AEItemKey.of(fixture.grid[1])) == 28, "水晶损毁后仍扣除了后续精华");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void toolBatchPreservesMultiStackDelivery(GameTestHelper helper) {
        var crystal = item("mysticalagriculture:infusion_crystal").getDefaultInstance();
        var fixture = new BatchRecipe(helper, "eap_issue176:multi_output", crystalGrid(crystal), true);
        fixture.seedStock(damaged(crystal, 7), 20);
        require(AEItemKey.of(damaged(crystal, 27)).equals(fixture.assertBatch(40, 20, 80)),
                "库存只够 20 份时水晶的最终磨损值错误");
        require(contents(fixture.stock.list).isEmpty(), "实际扣料与可供执行的 20 份不符");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void toolBatchPreservesEnchantedCrystal(GameTestHelper helper) {
        var crystal = item("mysticalagriculture:infusion_crystal").getDefaultInstance();
        crystal.enchant(helper.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.UNBREAKING), 2);
        var fixture = new BatchRecipe(helper, "eap_issue176:prudentium_essence", crystalGrid(crystal), true);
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
        var crystal = item("mysticalagriculture:infusion_crystal").getDefaultInstance();
        var fixture = new BatchRecipe(helper, "eap_issue176:prudentium_essence", crystalGrid(crystal), true);
        var coalGrid = new ItemStack[9];
        Arrays.setAll(coalGrid, slot -> new ItemStack(Items.COAL));
        var coal = new BatchRecipe(helper, "minecraft:coal_block", coalGrid, false);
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
        var saved = host.saveWithoutMetadata(fixture.level.registryAccess());
        var entries = saved.getList("toolBatches", Tag.TAG_COMPOUND);
        require(entries.size() == 2, "同一核心的两笔工具批未独立保存");
        var legacy = saved.copy();
        // 旧版工具批存档不包含普通合成队列，避免向第二个宿主重复载入同一批任务。
        legacy.remove("craftWork");
        legacy.remove("toolBatches");
        legacy.merge(entries.getCompound(0));
        var formerHost = new SuperAssemblerMatrixWallBlockEntity(host.getBlockPos().east(), host.getBlockState()) {
            @Override
            public long insertToNetwork(AEKey key, long amount) {
                fixture.stock.insert(key, amount, MODULATE);
                return amount;
            }
        };
        formerHost.setLevel(fixture.level);
        formerHost.loadTag(legacy, fixture.level.registryAccess());
        require(formerHost.saveWithoutMetadata(fixture.level.registryAccess()).getList("toolBatches", Tag.TAG_COMPOUND).size() == 1,
                "旧存档中的一笔工具批未完整迁移");
        var reformed = new SuperAssemblerMatrixCluster(host.getBlockPos(), host.getBlockPos().above());
        reformed.addPart(formerHost);
        reformed.addPart(host);
        reformed.addPart(fixture.hybrid);
        // 原核心仍有 11 份普通合成处于运行状态，另有两笔共 11 份的工具批。
        require(reformed.getAvailableExecutions() == 512 - 11 - 11 - 7, "重组后应计入旧核心的普通合成和两侧的工具批");
        legacy.putLong("toolBatchReadyAt", fixture.level.getGameTime());
        formerHost.loadTag(legacy, fixture.level.registryAccess());
        require(reformed.getAvailableExecutions() == 512 - 11 - 11, "已到交付时间的旧工具批仍然占用并行");
        reformed.tick(reformed.getStats().singleCraftTicks());
        reformed.tick(1);
        require(reformed.getAvailableExecutions() == 512 - 11, "旧核心的普通任务完成后应释放并行额度");
        require(fixture.stock.list.get(coal.output) == 1012, "旧核心的剩余 11 份普通合成应通过新核心交付一次");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void toolBatchReturnsCrystalFromCroppedGrid(GameTestHelper test) {
        var crystal = item("mysticalagriculture:infusion_crystal").getDefaultInstance();
        var grid = new ItemStack[9];
        Arrays.fill(grid, ItemStack.EMPTY);
        grid[TOOL_SLOT] = crystal;
        grid[7] = item("mysticalagriculture:inferium_essence").getDefaultInstance();
        var fixture = new BatchRecipe(test, "eap_issue176:cropped_tool", grid, true);
        fixture.seedStock(damaged(crystal, 7), 3);
        require(key(damaged(crystal, 10)).equals(fixture.assertBatch(3, 3, 3)),
                "裁剪左列和顶行后，应按配方局部格位返还水晶");
        test.succeed();
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static Map<AEKey, Long> contents(KeyCounter counter) {
        var result = new HashMap<AEKey, Long>();
        for (var entry : counter) {
            if (entry.getLongValue() != 0) result.put(entry.getKey(), entry.getLongValue());
        }
        return result;
    }

    private static final class BatchRecipe {
        private final ServerLevel level;
        private final ItemStack[] grid;
        private final StrictMolecularAssemblerPattern strict;
        private final SuperAssemblerMatrixCluster matrix;
        private final HybridCoreBlockEntity hybrid;
        private final ListCraftingInventory stock = new ListCraftingInventory(key -> {});
        private final AEItemKey output;

        BatchRecipe(GameTestHelper test, String recipe, ItemStack[] grid, boolean substitutes) {
            this.level = test.getLevel();
            this.grid = grid;
            var encoded = encode(level, recipe, grid, substitutes);
            var pos = test.absolutePos(BlockPos.ZERO);
            var wall = new SuperAssemblerMatrixWallBlockEntity(pos, ModBlocks.SUPER_ASSEMBLER_MATRIX_WALL.get().defaultBlockState()) {
                @Override
                public long insertToNetwork(AEKey key, long amount) {
                    stock.insert(key, amount, MODULATE);
                    return amount;
                }
            };
            hybrid = new HybridCoreBlockEntity(pos.above(), ModBlocks.ASSEMBLER_MATRIX_HYBRID_PLUS.get().defaultBlockState());
            wall.setLevel(level);
            hybrid.setLevel(level);
            matrix = new SuperAssemblerMatrixCluster(pos, pos.above());
            matrix.addPart(wall);
            matrix.addPart(hybrid);
            hybrid.getPatternInventory().setItemDirect(0, encoded);
            strict = (StrictMolecularAssemblerPattern) matrix.getAvailablePatterns().getFirst();
            output = (AEItemKey) strict.getPrimaryOutput().what();
        }

        void seedStock(ItemStack tool, int crafts) {
            for (int slot = 0; slot < grid.length; slot++) {
                if (slot != TOOL_SLOT && !grid[slot].isEmpty()) stock.insert(key(grid[slot]), crafts, MODULATE);
            }
            stock.insert(key(tool), 1, MODULATE);
        }

        KeyCounter[] extract() {
            return Objects.requireNonNull(CraftingCpuHelper.extractPatternInputs(strict, stock, level, new KeyCounter(), new KeyCounter()));
        }

        void queueScaled(SuperAssemblerMatrixCluster target, int crafts) {
            stock.insert(key(grid[0]), 9L * crafts, MODULATE);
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
            var offer = MatrixToolBatch.offer(strict, inputs, stock,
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
            var saved = host.saveWithoutMetadata(level.registryAccess());
            var restored = new SuperAssemblerMatrixWallBlockEntity(host.getBlockPos(), host.getBlockState());
            restored.loadTag(saved, level.registryAccess());
            var pending = restored.saveWithoutMetadata(level.registryAccess()).getList("toolBatches", Tag.TAG_COMPOUND)
                    .getCompound(0).getList("toolBatchReturns", Tag.TAG_COMPOUND);
            require(new GenericStack(output, outputCount).equals(GenericStack.readTag(level.registryAccess(), pending.getCompound(1))),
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
    }

    private static void checkCandidate(GameTestHelper test, String recipe, ItemStack[] grid, boolean substitutes,
            ItemStack candidate, boolean acceptedByAe2, boolean acceptedByMatrix) {
        var level = test.getLevel();
        var encoded = encode(level, recipe, grid, substitutes);
        var raw = (AECraftingPattern) Objects.requireNonNull(PatternDetailsHelper.decodePattern(encoded, level));
        var strict = StrictMolecularAssemblerPattern.wrap(raw);
        var primary = key(grid[TOOL_SLOT]);
        var offered = key(candidate);
        var description = recipe + ", candidate=" + offered + ", substitutes=" + substitutes;
        test.assertTrue(inputFor(raw, primary).isValid(offered, level) == acceptedByAe2
                        && raw.isItemValid(TOOL_SLOT, offered, level) == acceptedByAe2,
                "Unexpected AE2 control result for " + description);
        var input = inputFor(strict, primary);
        test.assertTrue(input.getPossibleInputs().length == 1, "Strict pattern advertised a substitute for " + description);
        test.assertTrue(input.isValid(offered, level) == acceptedByMatrix, "Wrong strict input result for " + description);
        test.assertTrue(strict.isItemValid(TOOL_SLOT, offered, level) == acceptedByMatrix, "Wrong matrix slot result for " + description);

        var cpu = new ListCraftingInventory(key -> {});
        var before = new KeyCounter();
        for (int slot = 0; slot < grid.length; slot++) {
            if (!grid[slot].isEmpty()) {
                var ingredient = slot == TOOL_SLOT ? offered : key(grid[slot]);
                cpu.insert(ingredient, 1, MODULATE);
                before.add(ingredient, 1);
            }
        }
        var extracted = CraftingCpuHelper.extractPatternInputs(strict, cpu, level, new KeyCounter(), new KeyCounter());
        test.assertTrue((extracted != null) == acceptedByMatrix, "Wrong CPU extraction result for " + description);
        if (acceptedByMatrix) {
            test.assertTrue(cpu.list.isEmpty(), "CPU left ingredients behind for " + description);
        } else {
            for (var entry : before) {
                test.assertTrue(cpu.list.get(entry.getKey()) == entry.getLongValue(), "Rejected extraction lost stock for " + description);
            }
        }
    }

    private static IPatternDetails.IInput inputFor(IMolecularAssemblerSupportedPattern pattern, AEItemKey primary) {
        return Arrays.stream(pattern.getInputs()).filter(input -> input.getPossibleInputs()[0].what().equals(primary))
                .findFirst().orElseThrow();
    }

    private static ItemStack encode(ServerLevel level, String id, ItemStack[] grid, boolean substitutes) {
        var holder = craftingRecipe(level, id);
        var recipe = holder.value();
        var input = CraftingInput.of(3, 3, Arrays.asList(grid));
        if (!recipe.matches(input, level)) {
            throw new IllegalStateException("Encoded grid does not match installed recipe " + id);
        }
        return PatternDetailsHelper.encodeCraftingPattern(holder, grid,
                recipe.assemble(input, level.registryAccess()), substitutes, false);
    }

    private static RecipeHolder<CraftingRecipe> craftingRecipe(ServerLevel level, String id) {
        var holder = level.getRecipeManager().byKey(ResourceLocation.parse(id))
                .orElseThrow(() -> new IllegalStateException("Missing test recipe " + id));
        return new RecipeHolder<>(holder.id(), (CraftingRecipe) holder.value());
    }

    private static ItemStack[] crystalGrid(ItemStack crystal) {
        var essence = item("mysticalagriculture:inferium_essence");
        return new ItemStack[] {
                ItemStack.EMPTY, new ItemStack(essence), ItemStack.EMPTY,
                new ItemStack(essence), crystal, new ItemStack(essence),
                ItemStack.EMPTY, new ItemStack(essence), ItemStack.EMPTY
        };
    }

    private static ItemStack damaged(ItemStack stack, int damage) {
        var copy = stack.copy();
        copy.setDamageValue(damage);
        return copy;
    }

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id))
                .orElseThrow(() -> new IllegalStateException("Missing required test item " + id));
    }

    private static AEItemKey key(ItemStack stack) {
        return Objects.requireNonNull(AEItemKey.of(stack));
    }
}
