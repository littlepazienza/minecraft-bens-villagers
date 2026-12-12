package bensvillagers;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Payload sent from server -> client containing all villager + POI data
 * needed to render the world map HUD.
 *
 * <p>Server-authoritative village data (computed {@link VillageRecord}s, custom
 * names, and villager->village assignment) is included so every client agrees.
 * The 2-arg constructor is kept for legacy callers/tests (empty village data).
 */
public record MapPayload(
        List<VillagerRecord> villagers,
        List<PoiRecord> pois,
        List<VillageRecord> villages,
        Map<Integer, String> villageNames,
        Map<UUID, String> villagerNames,
        Map<UUID, Integer> villagerVillage,
        Map<String, String> clusterNames,
        Map<UUID, RegionRecord> regionRecords,
        Map<UUID, bensvillagers.VillageRecord> villageRecords
) implements CustomPacketPayload {

    public MapPayload(List<VillagerRecord> villagers, List<PoiRecord> pois) {
        this(villagers, pois, List.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
    }

    /** Back-compat 6-arg ctor (empty cluster names + empty regions) for tests/legacy callers. */
    public MapPayload(List<VillagerRecord> villagers, List<PoiRecord> pois, List<VillageRecord> villages,
                      Map<Integer, String> villageNames, Map<UUID, String> villagerNames,
                      Map<UUID, Integer> villagerVillage) {
        this(villagers, pois, villages, villageNames, villagerNames, villagerVillage, Map.of(), Map.of(), Map.of());
    }

    /** Back-compat 8-arg ctor (empty stored-village records) for tests/legacy callers. */
    public MapPayload(List<VillagerRecord> villagers, List<PoiRecord> pois, List<VillageRecord> villages,
                      Map<Integer, String> villageNames, Map<UUID, String> villagerNames,
                      Map<UUID, Integer> villagerVillage, Map<String, String> clusterNames,
                      Map<UUID, RegionRecord> regionRecords) {
        this(villagers, pois, villages, villageNames, villagerNames, villagerVillage, clusterNames, regionRecords, Map.of());
    }

    public static final CustomPacketPayload.Type<MapPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, "map_data"));

    /**
     * Wire-format versioning (2026-12-12): client/server jar skew previously
     * disconnected players with DecoderException on join. Every payload now
     * starts with a magic + version varint. {@code FORMAT_VERSION} is written
     * by new encoders; readers auto-detect: versioned buffers use the new
     * format, unmarked buffers are parsed as the pre-versioning legacy format
     * (recordUuid absent). Decoding NEVER throws for a readable legacy/v2
     * payload — worst case it yields an empty payload. Combined with
     * {@link ModHelloPayload}, senders also learn the peer's version and only
     * send formats the peer declared.
     */
    public static final int FORMAT_MAGIC = 0x424D4150; // "BMAP"
    public static final int FORMAT_VERSION = 2;
    /** Format of builds before recordUuid was added (9 trailing sections differ). */
    public static final int LEGACY_FORMAT = 1;

    private static MapPayload readLegacy(FriendlyByteBuf buf) {
        return readBody(buf, LEGACY_FORMAT);
    }

    public record VillagerRecord(
            UUID uuid,
            String profession,
            int level,
            double x, double y, double z,
            Double bedX, Double bedY, Double bedZ,
            Double jobX, Double jobY, Double jobZ,
            Double bellX, Double bellY, Double bellZ,
            double commuteDist
    ) {}

    public record PoiRecord(
            String type, // 'bed', 'jobsite', 'bell', 'bell_claimed', etc.
            double x, double z,
            int claimed // 0 unclaimed, 1 claimed
    ) {}

    /** Server-computed village summary (one per connected POI component). */
    public record VillageRecord(
            int id,
            double cx, double cz,
            double radius,
            int beds, int jobs, int bells,
            int poiCount, int villagerCount,
            String defaultName,
            // Authoritative durable/transient VillageRecord UUID assigned by the
            // server gatherer (POI lineage). Clients MUST use this for identity —
            // geometric re-matching on the client picks stale records (the
            // "Village 3" bug). Null only in legacy/test constructions.
            UUID recordUuid
    ) {
        /** Legacy 10-arg construction (no authoritative record UUID). */
        public VillageRecord(int id, double cx, double cz, double radius,
                             int beds, int jobs, int bells,
                             int poiCount, int villagerCount, String defaultName) {
            this(id, cx, cz, radius, beds, jobs, bells, poiCount, villagerCount, defaultName, null);
        }
    }

    public static final StreamCodec<FriendlyByteBuf, MapPayload> CODEC = StreamCodec.of(
            MapPayload::write, MapPayload::read
    );

    /**
     * Tolerant entry point: detects the versioned envelope, falls back to the
     * legacy format, and NEVER throws (a malformed/skewed payload degrades to
     * an empty snapshot instead of disconnecting the player).
     */
    static MapPayload read(FriendlyByteBuf buf) {
        int readerIndex = buf.readerIndex();
        MapPayload result;
        try {
            if (buf.readableBytes() >= 5) {
                int magic = buf.getInt(readerIndex);
                if (magic == FORMAT_MAGIC) {
                    buf.readerIndex(readerIndex + Integer.BYTES);
                    int version = buf.readVarInt();
                    if (version >= LEGACY_FORMAT && version <= FORMAT_VERSION) {
                        result = readBody(buf, version);
                    } else {
                        Log.event("[compat] MapPayload: unsupported wire version " + version
                                + " (this build reads 1.." + FORMAT_VERSION + "); ignoring payload");
                        result = emptyPayload();
                    }
                    drainBuffer(buf);
                    return result;
                }
            }
            // No envelope: pre-versioning legacy format.
            result = readBody(buf, LEGACY_FORMAT);
        } catch (Throwable t) {
            Log.eventError("[compat] MapPayload decode failed; degrading to empty payload "
                    + "instead of disconnecting", t);
            result = emptyPayload();
        }
        // CRITICAL (2026-12-12 "271 bytes extra"): the framework rejects any
        // packet with unread bytes and DISCONNECTS. Every return path must
        // leave the buffer fully consumed — including a successful legacy
        // parse that stopped early on a skewed stream.
        drainBuffer(buf);
        return result;
    }

    /** Consume any unread bytes so the packet framework never sees leftovers. */
    static void drainBuffer(FriendlyByteBuf buf) {
        try {
            if (buf.readableBytes() > 0) buf.skipBytes(buf.readableBytes());
        } catch (Throwable ignored) {}
    }

    static MapPayload emptyPayload() {
        return new MapPayload(List.of(), List.of());
    }

    private static MapPayload readBody(FriendlyByteBuf buf, int version) {
        int vilCount = buf.readVarInt();
        List<VillagerRecord> villagers = new ArrayList<>();
        for (int i = 0; i < vilCount; i++) {
            UUID uuid = buf.readUUID();
            String profession = buf.readUtf(32);
            int level = buf.readByte();
            double x = buf.readDouble();
            double y = buf.readDouble();
            double z = buf.readDouble();
            Double bx = buf.readBoolean() ? buf.readDouble() : null;
            Double by = buf.readBoolean() ? buf.readDouble() : null;
            Double bz = buf.readBoolean() ? buf.readDouble() : null;
            Double jx = buf.readBoolean() ? buf.readDouble() : null;
            Double jy = buf.readBoolean() ? buf.readDouble() : null;
            Double jz = buf.readBoolean() ? buf.readDouble() : null;
            Double bx2 = buf.readBoolean() ? buf.readDouble() : null;
            Double by2 = buf.readBoolean() ? buf.readDouble() : null;
            Double bz2 = buf.readBoolean() ? buf.readDouble() : null;
            double commute = buf.readDouble();
            villagers.add(new VillagerRecord(
                    uuid, profession, level, x, y, z,
                    bx, by, bz, jx, jy, jz, bx2, by2, bz2, commute
            ));
        }
        int poiCount = buf.readVarInt();
        List<PoiRecord> pois = new ArrayList<>();
        for (int i = 0; i < poiCount; i++) {
            String type = buf.readUtf(32);
            double px = buf.readDouble();
            double pz = buf.readDouble();
            int claimed = buf.readByte();
            pois.add(new PoiRecord(type, px, pz, claimed));
        }
        // Villages (server-authoritative summaries)
        int vilVillageCount = buf.readVarInt();
        List<VillageRecord> villages = new ArrayList<>();
        for (int i = 0; i < vilVillageCount; i++) {
            int id = buf.readInt();
            double cx = buf.readDouble();
            double cz = buf.readDouble();
            double radius = buf.readDouble();
            int beds = buf.readInt();
            int jobs = buf.readInt();
            int bells = buf.readInt();
            int poiCount2 = buf.readInt();
            int villagerCount = buf.readInt();
            String defaultName = buf.readUtf(64);
            UUID recordUuid = (version >= 2 && buf.readBoolean()) ? buf.readUUID() : null;
            villages.add(new VillageRecord(id, cx, cz, radius, beds, jobs, bells, poiCount2, villagerCount, defaultName, recordUuid));
        }
        // Village names
        int vnCount = buf.readVarInt();
        Map<Integer, String> villageNames = new HashMap<>();
        for (int i = 0; i < vnCount; i++) villageNames.put(buf.readInt(), buf.readUtf(64));
        // Villager names
        int villNCount = buf.readVarInt();
        Map<UUID, String> villagerNames = new HashMap<>();
        for (int i = 0; i < villNCount; i++) villagerNames.put(buf.readUUID(), buf.readUtf(64));
        // Villager -> village assignment
        int vvCount = buf.readVarInt();
        Map<UUID, Integer> villagerVillage = new HashMap<>();
        for (int i = 0; i < vvCount; i++) villagerVillage.put(buf.readUUID(), buf.readInt());
        // Cluster names (string key -> custom name)
        int cnCount = buf.readVarInt();
        Map<String, String> clusterNames = new HashMap<>();
        for (int i = 0; i < cnCount; i++) clusterNames.put(buf.readUtf(64), buf.readUtf(64));
        // Region records (UUID -> RegionRecord)
        int rrCount = buf.readVarInt();
        Map<UUID, RegionRecord> regionRecords = new HashMap<>();
        for (int i = 0; i < rrCount; i++) {
            UUID id = buf.readUUID();
            String name = buf.readUtf(64);
            double cx = buf.readDouble();
            double cz = buf.readDouble();
            double radius = buf.readDouble();
            regionRecords.put(id, new RegionRecord(id, name, cx, cz, radius));
        }
        // Village records (UUID -> VillageRecord)
        int vrCount = buf.readVarInt();
        Map<UUID, bensvillagers.VillageRecord> villageRecords = new HashMap<>();
        for (int i = 0; i < vrCount; i++) {
            UUID id = buf.readUUID();
            String name = buf.readUtf(64);
            double cx = buf.readDouble();
            double cz = buf.readDouble();
            double radius = buf.readDouble();
            villageRecords.put(id, new bensvillagers.VillageRecord(id, name, cx, cz, radius));
        }
        return new MapPayload(villagers, pois, villages, villageNames, villagerNames, villagerVillage,
                clusterNames, regionRecords, villageRecords);
    }

    static void write(FriendlyByteBuf buf, MapPayload payload) {
        write(buf, payload, FORMAT_VERSION);
    }

    /** Write with an explicit format version (legacy peers get LEGACY_FORMAT). */
    static void write(FriendlyByteBuf buf, MapPayload payload, int version) {
        buf.writeInt(FORMAT_MAGIC);
        buf.writeVarInt(version);
        writeBody(buf, payload, version);
    }

    private static void writeBody(FriendlyByteBuf buf, MapPayload payload, int version) {
        buf.writeVarInt(payload.villagers.size());
        for (var v : payload.villagers) {
            buf.writeUUID(v.uuid());
            buf.writeUtf(v.profession(), 32);
            buf.writeByte(v.level());
            buf.writeDouble(v.x());
            buf.writeDouble(v.y());
            buf.writeDouble(v.z());
            writeOptDouble(buf, v.bedX());
            writeOptDouble(buf, v.bedY());
            writeOptDouble(buf, v.bedZ());
            writeOptDouble(buf, v.jobX());
            writeOptDouble(buf, v.jobY());
            writeOptDouble(buf, v.jobZ());
            writeOptDouble(buf, v.bellX());
            writeOptDouble(buf, v.bellY());
            writeOptDouble(buf, v.bellZ());
            buf.writeDouble(v.commuteDist());
        }
        buf.writeVarInt(payload.pois.size());
        for (var p : payload.pois) {
            buf.writeUtf(p.type(), 32);
            buf.writeDouble(p.x());
            buf.writeDouble(p.z());
            buf.writeByte(p.claimed());
        }
        // Villages
        buf.writeVarInt(payload.villages.size());
        for (var v : payload.villages) {
            buf.writeInt(v.id());
            buf.writeDouble(v.cx());
            buf.writeDouble(v.cz());
            buf.writeDouble(v.radius());
            buf.writeInt(v.beds());
            buf.writeInt(v.jobs());
            buf.writeInt(v.bells());
            buf.writeInt(v.poiCount());
            buf.writeInt(v.villagerCount());
            buf.writeUtf(v.defaultName, 64);
            if (version >= 2) {
                buf.writeBoolean(v.recordUuid() != null);
                if (v.recordUuid() != null) buf.writeUUID(v.recordUuid());
            }
        }
        // Village names
        buf.writeVarInt(payload.villageNames.size());
        for (var e : payload.villageNames.entrySet()) {
            buf.writeInt(e.getKey());
            buf.writeUtf(e.getValue(), 64);
        }
        // Villager names
        buf.writeVarInt(payload.villagerNames.size());
        for (var e : payload.villagerNames.entrySet()) {
            buf.writeUUID(e.getKey());
            buf.writeUtf(e.getValue(), 64);
        }
        // Villager -> village
        buf.writeVarInt(payload.villagerVillage.size());
        for (var e : payload.villagerVillage.entrySet()) {
            buf.writeUUID(e.getKey());
            buf.writeInt(e.getValue());
        }
        // Cluster names
        buf.writeVarInt(payload.clusterNames.size());
        for (var e : payload.clusterNames.entrySet()) {
            buf.writeUtf(e.getKey(), 64);
            buf.writeUtf(e.getValue(), 64);
        }
        // Region records
        buf.writeVarInt(payload.regionRecords.size());
        for (var e : payload.regionRecords.entrySet()) {
            RegionRecord r = e.getValue();
            buf.writeUUID(r.id());
            buf.writeUtf(r.name(), 64);
            buf.writeDouble(r.centerX());
            buf.writeDouble(r.centerZ());
            buf.writeDouble(r.radius());
        }
        // Village records
        buf.writeVarInt(payload.villageRecords.size());
        for (var e : payload.villageRecords.entrySet()) {
            bensvillagers.VillageRecord v = e.getValue();
            buf.writeUUID(v.id());
            buf.writeUtf(v.name(), 64);
            buf.writeDouble(v.centerX());
            buf.writeDouble(v.centerZ());
            buf.writeDouble(v.radius());
        }
    }

    static void writeOptDouble(FriendlyByteBuf buf, Double d) {
        buf.writeBoolean(d != null);
        if (d != null) buf.writeDouble(d);
    }

    @Override
    public CustomPacketPayload.Type<MapPayload> type() {
        return TYPE;
    }
}