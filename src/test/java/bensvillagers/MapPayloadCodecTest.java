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
}
