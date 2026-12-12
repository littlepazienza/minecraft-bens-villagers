package bensvillagers;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;

import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
/**
 * Minecraft integration test for {@link MapPayload} codec round-trip.
 *
 * Requires the minecraft runtime (FriendlyByteBuf is a Netty/Minecraft class),
 * so it lives in src/minecraftTest/java and runs with the game directory.
 */
@DisplayName("MapPayload codec")
class MapPayloadCodecTest {

    private static MapPayload.VillagerRecord sampleVillager() {
        return new MapPayload.VillagerRecord(
                UUID.randomUUID(), "fisherman", 1,
                10.5, 64.0, 20.5,
                5.0, 64.0, 5.0,     // bed
                15.0, 64.0, 25.0,    // job
                null, null, null,    // bell
                10.0                 // commute dist
        );
    }

    private static MapPayload.PoiRecord samplePoi() {
        return new MapPayload.PoiRecord("bed", 100.0, 200.0, 1);
    }

    @Test
    @DisplayName("write then read preserves all fields")
    void roundTrip() {
        MapPayload.VillagerRecord v = sampleVillager();
        MapPayload.PoiRecord p = samplePoi();
        MapPayload original = new MapPayload(
            List.of(v),
            List.of(p),
            List.<MapPayload.VillageRecord>of(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>()
        );

        // Encode
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        MapPayload.write(buf, original);

        // Copy bytes and decode from a fresh buffer
        byte[] bytes = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), bytes);
        FriendlyByteBuf buf2 = new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes));
        MapPayload decoded = MapPayload.read(buf2);

        // Villager round-trip
        assertEquals(1, decoded.villagers().size());
        MapPayload.VillagerRecord dv = decoded.villagers().get(0);
        assertEquals(v.uuid(), dv.uuid());
        assertEquals(v.profession(), dv.profession());
        assertEquals(v.level(), dv.level());
        assertEquals(v.x(), dv.x());
        assertEquals(v.y(), dv.y());
        assertEquals(v.z(), dv.z());
        assertEquals(v.bedX(), dv.bedX());
        assertEquals(v.bedY(), dv.bedY());
        assertEquals(v.bedZ(), dv.bedZ());
        assertEquals(v.jobX(), dv.jobX());
        assertEquals(v.jobY(), dv.jobY());
        assertEquals(v.jobZ(), dv.jobZ());
        assertEquals(v.bellX(), dv.bellX());
        assertEquals(v.bellY(), dv.bellY());
        assertEquals(v.bellZ(), dv.bellZ());
        assertEquals(v.commuteDist(), dv.commuteDist());

        // POI round-trip
        assertEquals(1, decoded.pois().size());
        MapPayload.PoiRecord dp = decoded.pois().get(0);
        assertEquals(p.type(), dp.type());
        assertEquals(p.x(), dp.x());
        assertEquals(p.z(), dp.z());
        assertEquals(p.claimed(), dp.claimed());
    }

    @Test
    @DisplayName("null optional fields survive round-trip")
    void nullOptionals() {
        MapPayload.VillagerRecord v = new MapPayload.VillagerRecord(
                UUID.randomUUID(), "nitwit", 0,
                1.0, 64.0, 1.0,
                null, null, null,   // no bed
                null, null, null,   // no job
                null, null, null,   // no bell
                0.0
        );
        MapPayload original = new MapPayload(
            List.of(v),
            List.<MapPayload.PoiRecord>of(),
            List.<MapPayload.VillageRecord>of(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>()
        );

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        MapPayload.write(buf, original);
        byte[] bytes = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), bytes);
        FriendlyByteBuf buf2 = new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes));
        MapPayload decoded = MapPayload.read(buf2);

        assertEquals(1, decoded.villagers().size());
        MapPayload.VillagerRecord dv = decoded.villagers().get(0);
        assertNull(dv.bedX());
        assertNull(dv.bedY());
        assertNull(dv.bedZ());
        assertNull(dv.jobX());
        assertNull(dv.jobY());
        assertNull(dv.jobZ());
        assertNull(dv.bellX());
        assertNull(dv.bellY());
        assertNull(dv.bellZ());
    }

    @Test
    @DisplayName("empty payload round-trips")
    void empty() {
        MapPayload original = new MapPayload(
            List.<MapPayload.VillagerRecord>of(),
            List.<MapPayload.PoiRecord>of(),
            List.<MapPayload.VillageRecord>of(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>()
        );

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        MapPayload.write(buf, original);
        byte[] bytes = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), bytes);
        FriendlyByteBuf buf2 = new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes));
        MapPayload decoded = MapPayload.read(buf2);

        assertEquals(0, decoded.villagers().size());
        assertEquals(0, decoded.pois().size());
    }

    @Test
    @DisplayName("MapViewPayload open/closed round-trips")
    void mapViewPayloadRoundTrip() {
        for (boolean open : new boolean[] { true, false }) {
            MapViewPayload original = new MapViewPayload(open);
            MapViewPayload decoded = MapViewPayload.roundTrip(original);
            assertEquals(open, decoded.open(), "round-trip should preserve open=" + open);
        }
    }

    // ---- Compat: jar skew must never disconnect (2026-12-12) ----

    private MapPayload samplePayload() {
        var recUuid = UUID.randomUUID();
        var village = new MapPayload.VillageRecord(
                968, 488.0, 610.0, 224.0, 10, 5, 1, 16, 9, "Savanna Village", recUuid);
        return new MapPayload(
                List.of(), List.of(samplePoi()), List.of(village),
                new HashMap<>(), new HashMap<>(), new HashMap<>(),
                new HashMap<>(), new HashMap<>(), new HashMap<>());
    }

    @Test
    @DisplayName("legacy-format payload decodes without recordUuid (old server)")
    void legacyFormatDecodes() {
        MapPayload original = samplePayload();
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        MapPayload.write(buf, original, MapPayload.LEGACY_FORMAT);
        MapPayload decoded = MapPayload.read(buf);
        assertEquals(1, decoded.pois().size());
        assertEquals(1, decoded.villages().size());
        assertNull(decoded.villages().get(0).recordUuid(),
                "legacy format has no recordUuid field");
        assertEquals("Savanna Village", decoded.villages().get(0).defaultName());
    }

    @Test
    @DisplayName("v2 payload round-trips recordUuid")
    void v2RoundTripsRecordUuid() {
        MapPayload original = samplePayload();
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        MapPayload.write(buf, original);
        MapPayload decoded = MapPayload.read(buf);
        assertEquals(original.villages().get(0).recordUuid(), decoded.villages().get(0).recordUuid());
    }

    @Test
    @DisplayName("garbage bytes degrade to empty payload, never throw")
    void garbageDegradesToEmpty() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(
                new byte[] { 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11 }));
        MapPayload decoded = MapPayload.read(buf); // must not throw
        assertNotNull(decoded);
        assertEquals(0, decoded.villagers().size());
    }

    @Test
    @DisplayName("future wire version is ignored, not fatal")
    void futureVersionIgnored() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeInt(MapPayload.FORMAT_MAGIC);
        buf.writeVarInt(99);
        buf.writeBytes(new byte[] { 1, 2, 3 });
        MapPayload decoded = MapPayload.read(buf);
        assertEquals(0, decoded.villagers().size());
    }

    @Test
    @DisplayName("trailing bytes are drained (never 'bytes extra' disconnect)")
    void trailingBytesDrained() {
        // Regression 2026-12-12: "Packet ... was larger than I expected, found
        // 271 bytes extra" — decoders must consume the ENTIRE buffer on every
        // path or the framework disconnects the player.
        MapPayload original = samplePayload();
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        MapPayload.write(buf, original, MapPayload.LEGACY_FORMAT);
        byte[] bytes = new byte[buf.readableBytes() + 271];
        buf.getBytes(buf.readerIndex(), bytes, 0, buf.readableBytes());
        java.util.Arrays.fill(bytes, buf.readableBytes(), bytes.length, (byte) 7);
        FriendlyByteBuf skewed = new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes));
        MapPayload decoded = MapPayload.read(skewed);
        assertEquals(1, decoded.pois().size());
        assertEquals(0, skewed.readableBytes(), "decoder must drain the buffer completely");
    }

    @Test
    @DisplayName("truncated payload degrades to empty, never throws")
    void truncatedDegrades() {
        MapPayload original = samplePayload();
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        MapPayload.write(buf, original);
        byte[] half = new byte[buf.readableBytes() / 2];
        buf.getBytes(buf.readerIndex(), half);
        FriendlyByteBuf cut = new FriendlyByteBuf(Unpooled.wrappedBuffer(half));
        MapPayload decoded = MapPayload.read(cut); // must not throw
        assertNotNull(decoded);
        assertEquals(0, cut.readableBytes());
    }

    @Test
    @DisplayName("ModHelloPayload round-trips")
    void modHelloRoundTrip() {
        assertEquals(MapPayload.FORMAT_VERSION,
                ModHelloPayload.roundTrip(new ModHelloPayload(MapPayload.FORMAT_VERSION)).formatVersion());
    }
}
