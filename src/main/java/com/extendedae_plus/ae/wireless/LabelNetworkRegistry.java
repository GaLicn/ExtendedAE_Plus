package com.extendedae_plus.ae.wireless;

import appeng.api.networking.GridFlags;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridNodeListener;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.networking.IManagedGridNode;
import com.extendedae_plus.ExtendedAEPlus;
import com.extendedae_plus.config.ModConfigs;
import com.extendedae_plus.content.wireless.LabeledWirelessTransceiverBlockEntity;
import com.extendedae_plus.init.ModItems;
import com.extendedae_plus.util.wireless.WirelessTeamUtil;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 标签无线网络注册中心（SavedData）。
 * - 负责标签到频道（频率）的分配与复用；
 * - 创建/销毁虚拟节点，所有收发器连接到同一虚拟节点；
 * - 持久化端点位置，在对应方块被移除或改绑时注销端点。
 */
public class LabelNetworkRegistry extends SavedData {
    public static final String SAVE_ID = ExtendedAEPlus.MODID + "_label_networks";

    private static final Factory<LabelNetworkRegistry> FACTORY =
            new Factory<>(LabelNetworkRegistry::new, LabelNetworkRegistry::load);
    private static final long CHANNEL_START = 1_000_000L;

    private final Map<Key, LabelNetwork> networks = new HashMap<>();
    private final Map<Long, LabelNetwork> networksByChannel = new HashMap<>();
    private final Map<EndpointRef, Set<LabelNetwork>> memberships = new HashMap<>();
    private final Set<LabeledWirelessTransceiverBlockEntity> loadedEndpoints =
            Collections.newSetFromMap(new IdentityHashMap<>());
    private long nextChannel = CHANNEL_START;

    /* 入口 API */

    public static LabelNetworkRegistry get(MinecraftServer server) {
        ServerLevel level = server.getLevel(ServerLevel.OVERWORLD);
        return level.getDataStorage().computeIfAbsent(FACTORY, SAVE_ID);
    }

    public record LabelNetworkSnapshot(String label, long channel) {}

    public static LabelNetworkRegistry get(ServerLevel level) {
        return get(level.getServer());
    }

    /**
     * 规范化标签：trim；保持大小写敏感。
     */
    public static String normalizeLabel(String raw) {
        if (raw == null) return null;
        String t = raw.trim();
        if (t.isEmpty()) return null;
        if (t.length() > 64) {
            t = t.substring(0, 64);
        }
        // 过滤非法字符
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == '_' || c == '-')) {
                return null;
            }
        }
        return t;
    }

    /** 绑定标签，并将已有端点迁移到当前维度和队伍所属的网络。 */
    public synchronized @Nullable LabelNetwork register(ServerLevel level, String label, @Nullable UUID placerId,
            IWirelessEndpoint endpoint, long previousChannel) {
        var key = key(level, label, placerId);
        LabelNetwork network = networks.get(key);
        if (network == null) {
            if (nextChannel == Long.MAX_VALUE) return null;
            network = new LabelNetwork(key.dim(), label, nextChannel);
            if (!network.ensureVirtualNode(level)) return null;
            nextChannel++;
            networks.put(key, network);
            networksByChannel.put(network.channel(), network);
            setDirty();
        } else if (!network.ensureVirtualNode(level)) {
            return null;
        }

        var ref = new EndpointRef(level.dimension(), endpoint.getBlockPos());
        removeMemberships(ref, previousChannel, network);
        if (network.endpoints.add(ref)) {
            memberships.computeIfAbsent(ref, ignored -> new HashSet<>()).add(network);
            setDirty();
        }
        return network;
    }

    /** 频道号是持久绑定标识，旧频道删除后同名网络需由玩家重新绑定。 */
    public synchronized @Nullable LabelNetwork restore(ServerLevel level, String label, @Nullable UUID placerId,
            IWirelessEndpoint endpoint, long channel) {
        var previous = networksByChannel.get(channel);
        if (previous == null || !previous.label.equals(label)) return null;
        return register(level, label, placerId, endpoint, channel);
    }

    /** 注销端点的持久化关联，保留网络定义。 */
    public synchronized void unregister(IWirelessEndpoint endpoint, long previousChannel) {
        ServerLevel level = endpoint.getServerLevel();
        if (level == null) return;
        removeMemberships(new EndpointRef(level.dimension(), endpoint.getBlockPos()), previousChannel, null);
    }

    private void removeMemberships(EndpointRef ref, long previousChannel, @Nullable LabelNetwork keep) {
        removeLegacyMembership(ref.pos(), previousChannel);
        var attached = memberships.get(ref);
        if (attached != null && (attached.size() != 1 || !attached.contains(keep))) {
            for (var network : List.copyOf(attached)) {
                if (network != keep) removeMembership(network, ref);
            }
        }
    }

    private void removeLegacyMembership(BlockPos pos, long channel) {
        var previous = networksByChannel.get(channel);
        if (previous != null) {
            // 旧版跨维端点缺少维度，仅在其原频道内按坐标清理。
            removeMembership(previous, new EndpointRef(null, pos));
        }
    }

    private void removeMembership(LabelNetwork network, EndpointRef ref) {
        if (network.endpoints.remove(ref)) {
            var attached = memberships.get(ref);
            attached.remove(network);
            if (attached.isEmpty()) memberships.remove(ref);
            setDirty();
        }
    }

    public synchronized void addLoadedEndpoint(LabeledWirelessTransceiverBlockEntity endpoint) {
        loadedEndpoints.add(endpoint);
    }

    public synchronized void removeLoadedEndpoint(LabeledWirelessTransceiverBlockEntity endpoint) {
        loadedEndpoints.remove(endpoint);
    }

    public synchronized void refreshLoadedEndpoints() {
        var endpoints = List.copyOf(loadedEndpoints);
        // 先断开所有需要迁移的端点，避免旧频道通过尚未迁移的端点并入新频道。
        for (var endpoint : endpoints) {
            var level = endpoint.getServerLevel();
            var current = networksByChannel.get(endpoint.getFrequency());
            if (level != null && current != null
                    && networks.get(key(level, current.label, endpoint.getPlacerId())) != current) {
                endpoint.disconnectLabelLink();
            }
        }
        for (var endpoint : endpoints) {
            endpoint.refreshLabel();
        }
    }

    public synchronized void shutdownAllVirtualNodes() {
        for (LabelNetwork net : networks.values()) {
            net.destroyVirtualNode();
        }
    }

    public synchronized @Nullable LabelNetwork getNetwork(ServerLevel level, String rawLabel, @Nullable UUID placerId) {
        String label = normalizeLabel(rawLabel);
        if (label == null) return null;
        return networks.get(key(level, label, placerId));
    }

    /**
     * 显式删除一个网络（销毁虚拟节点），仅在 UI “删除” 时调用。
     */
    public synchronized boolean removeNetwork(ServerLevel level, @Nullable String rawLabel, @Nullable UUID placerId) {
        String label = normalizeLabel(rawLabel);
        if (label == null) return false;
        LabelNetwork net = networks.remove(key(level, label, placerId));
        if (net == null) return false;

        networksByChannel.remove(net.channel());
        for (var ref : List.copyOf(net.endpoints)) {
            removeMembership(net, ref);
        }
        setDirty();
        for (var endpoint : List.copyOf(loadedEndpoints)) {
            if (endpoint.getFrequency() == net.channel()) endpoint.clearLabel();
        }
        net.destroyVirtualNode();
        return true;
    }

    /**
     * 获取当前玩家所属网络列表（按频道排序）。
     */
    public synchronized List<LabelNetworkSnapshot> listNetworks(ServerLevel level, @Nullable UUID placerId) {
        UUID owner = networkOwner(level, placerId);
        ResourceKey<Level> dimKey = networkDimension(level);
        List<LabelNetworkSnapshot> list = new ArrayList<>();
        for (Map.Entry<Key, LabelNetwork> entry : networks.entrySet()) {
            Key key = entry.getKey();
            if (!Objects.equals(key.owner(), owner)) continue;
            if (!Objects.equals(key.dim(), dimKey)) continue;
            list.add(new LabelNetworkSnapshot(key.label(), entry.getValue().channel()));
        }
        list.sort(Comparator.comparingLong(LabelNetworkSnapshot::channel));
        return list;
    }

    private static Key key(ServerLevel level, String label, @Nullable UUID placerId) {
        return new Key(networkDimension(level), label, networkOwner(level, placerId));
    }

    private static @Nullable ResourceKey<Level> networkDimension(ServerLevel level) {
        return ModConfigs.WIRELESS_CROSS_DIM_ENABLE.get() ? null : level.dimension();
    }

    private static UUID networkOwner(ServerLevel level, @Nullable UUID placerId) {
        return placerId == null ? WirelessMasterRegistry.PUBLIC_NETWORK_UUID : WirelessTeamUtil.getNetworkOwnerUUID(level, placerId);
    }

    /* 序列化 */

    @Override
    public @NotNull CompoundTag save(@NotNull CompoundTag tag, HolderLookup.Provider registries) {
        tag.putLong("nextChannel", nextChannel);
        ListTag list = new ListTag();
        networks.forEach((k, v) -> {
            CompoundTag nbt = new CompoundTag();
            nbt.putString("label", k.label());
            if (k.dim() != null) {
                nbt.putString("dim", k.dim().location().toString());
            }
            nbt.putUUID("owner", k.owner());
            nbt.putLong("channel", v.channel);
            nbt.put("endpoints", v.saveEndpoints());
            list.add(nbt);
        });
        tag.put("networks", list);
        return tag;
    }

    public static LabelNetworkRegistry load(CompoundTag tag, HolderLookup.Provider registries) {
        LabelNetworkRegistry reg = new LabelNetworkRegistry();
        reg.nextChannel = Math.max(CHANNEL_START, tag.getLong("nextChannel"));
        ListTag list = tag.getList("networks", CompoundTag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag nbt = list.getCompound(i);
            String label = nbt.getString("label");
            ResourceKey<Level> dim = nbt.contains("dim") ? ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(nbt.getString("dim"))) : null;
            UUID owner = nbt.getUUID("owner");
            long channel = nbt.getLong("channel");
            LabelNetwork net = new LabelNetwork(dim, label, channel);
            net.loadEndpoints(nbt.getList("endpoints", CompoundTag.TAG_COMPOUND));
            reg.networks.put(new Key(dim, label, owner), net);
            reg.networksByChannel.put(channel, net);
            for (var ref : net.endpoints) {
                reg.memberships.computeIfAbsent(ref, ignored -> new HashSet<>()).add(net);
            }
            reg.nextChannel = Math.max(reg.nextChannel, channel == Long.MAX_VALUE ? channel : channel + 1);
        }
        return reg;
    }

    /* 内部类型 */

    public record Key(@Nullable ResourceKey<Level> dim, String label, UUID owner) {}

    public static class LabelNetwork {
        private final ResourceKey<Level> dim; // null 表示跨维共用
        private final String label;
        private final long channel;
        private final Set<EndpointRef> endpoints = new HashSet<>();

        @Nullable
        private IManagedGridNode managedNode;
        @Nullable
        private VirtualLabelNodeHost virtualHost;

        LabelNetwork(@Nullable ResourceKey<Level> dim, String label, long channel) {
            this.dim = dim;
            this.label = label;
            this.channel = channel;
        }

        public long channel() {
            return channel;
        }

        public ResourceKey<Level> dim() {
            return dim;
        }

        public @Nullable IGridNode node() {
            return managedNode == null ? null : managedNode.getNode();
        }

        /**
         * 确保虚拟节点存在；若已存在则复用。
         */
        public boolean ensureVirtualNode(ServerLevel level) {
            if (managedNode != null && managedNode.getNode() != null) {
                return true;
            }
            ServerLevel hostLevel = dim == null ? level.getServer().getLevel(ServerLevel.OVERWORLD) : level.getServer().getLevel(dim);
            if (hostLevel == null) return false;

            // 创建虚拟节点（非 in-world）
            this.virtualHost = new VirtualLabelNodeHost();
            this.managedNode = GridHelper.createManagedNode(virtualHost, NodeListener.INSTANCE);
            this.virtualHost.setManagedNode(this.managedNode);
            // 虚拟节点不占用频道，且提供致密（32）频道能力
            this.managedNode.setFlags(GridFlags.DENSE_CAPACITY);
            this.managedNode.setIdlePowerUsage(0.0);
            this.managedNode.setInWorldNode(false);
            this.managedNode.setVisualRepresentation(ModItems.LABELED_WIRELESS_TRANSCEIVER.get().getDefaultInstance());
            this.managedNode.setTagName("label_net_" + label);
            this.managedNode.create(hostLevel, null);
            return true;
        }

        public void destroyVirtualNode() {
            if (managedNode != null) {
                managedNode.destroy();
            }
            managedNode = null;
            virtualHost = null;
        }

        void releaseIfIdle() {
            var node = node();
            if (node != null && node.getConnections().isEmpty()) {
                destroyVirtualNode();
            }
        }

        public ListTag saveEndpoints() {
            ListTag list = new ListTag();
            for (EndpointRef ref : endpoints) {
                list.add(ref.save());
            }
            return list;
        }

        private void loadEndpoints(ListTag list) {
            endpoints.clear();
            for (int i = 0; i < list.size(); i++) {
                var ref = EndpointRef.load(list.getCompound(i));
                endpoints.add(ref.dim() == null && dim != null ? new EndpointRef(dim, ref.pos()) : ref);
            }
        }

        public int connectedEndpointCount() {
            var node = node();
            return node == null ? 0 : node.getConnections().size();
        }
    }

    public record EndpointRef(@Nullable ResourceKey<Level> dim, BlockPos pos) {
        public CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            if (dim != null) {
                tag.putString("dim", dim.location().toString());
            }
            tag.putLong("pos", pos.asLong());
            return tag;
        }

        public static EndpointRef load(CompoundTag tag) {
            ResourceKey<Level> d = tag.contains("dim")
                    ? ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(tag.getString("dim")))
                    : null;
            BlockPos p = BlockPos.of(tag.getLong("pos"));
            return new EndpointRef(d, p);
        }
    }

    enum NodeListener implements IGridNodeListener<VirtualLabelNodeHost> {
        INSTANCE;

        @Override
        public void onSaveChanges(VirtualLabelNodeHost host, IGridNode node) {}

        @Override
        public void onStateChanged(VirtualLabelNodeHost host, IGridNode node, IGridNodeListener.State state) {}

        @Override
        public void onInWorldConnectionChanged(VirtualLabelNodeHost host, IGridNode node) {}

        @Override
        public void onGridChanged(VirtualLabelNodeHost host, IGridNode node) {}

        @Override
        public void onOwnerChanged(VirtualLabelNodeHost host, IGridNode node) {}
    }

    /**
     * 虚拟标签网络节点宿主，不在世界中放置实体。
     */
    static class VirtualLabelNodeHost implements IInWorldGridNodeHost {
        private IManagedGridNode managedNode;

        void setManagedNode(IManagedGridNode managedNode) {
            this.managedNode = managedNode;
        }

        @Override
        public @Nullable IGridNode getGridNode(@Nullable Direction dir) {
            return managedNode == null ? null : managedNode.getNode();
        }
    }
}
