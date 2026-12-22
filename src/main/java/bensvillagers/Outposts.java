package bensvillagers;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.phys.AABB;

/**
 * A raider who gets away takes the keepsake to the nearest outpost. Nobody walks there: the raider
 * no longer has it, and it is in the chest once the outpost is loaded.
 */
final class Outposts {
    /** How far an outpost may be from where the villager died. */
    static final double RANGE = 1000;
    /** Outposts are at most one to a square of 32 chunks: this many squares around cover the range. */
    private static final int SQUARES = 2;
    /** With a player this near, a raider hasn't got away yet. */
    private static final double NEAR = 64;
    private static final int DAY = 24000;
    /** How often it is written down that a player is still near. */
    private static final int NOTE_EVERY = 1200;
    private static final Identifier TOWER = Identifier.withDefaultNamespace("pillager_outpost/watchtower");

    private final Supplier<VillageStore> store;
    private final Deeds deeds;
    /** Raiders of a lost raid with no outpost in range: not looked for again until a day has passed. */
    private final Set<UUID> none = new HashSet<>();

    Outposts(Supplier<VillageStore> store, Deeds deeds) {
        this.store = store;
        this.deeds = deeds;
    }

    void reset() {
        none.clear();
    }

    /** Once a second. */
    void tick(ServerLevel level) {
        boolean looked = false;
        for (Death death : store.get().allDeaths()) {
            switch (death.state()) {
                case CARRIED -> {
                    // Looking for an outpost takes a moment, so one at a time.
                    if (death.cause() == Death.Cause.RAID && !looked && gotAway(level, death)) {
                        looked = true;
                        take(level, death);
                    }
                }
                case TAKEN -> store(level, death);
                case OUTPOST -> watch(level, death);
                default -> {}
            }
        }
    }

    // ---- Getting away ----

    private boolean gotAway(ServerLevel level, Death death) {
        long now = level.getOverworldClockTime();
        Entity holder = level.getEntity(death.holder());
        if (holder instanceof Raider raider && raider.getCurrentRaid() != null && raider.getCurrentRaid().isLoss()
                && !none.contains(death.villager())) return true;
        Long since = store.get().aloneSince(death.villager());
        boolean near = holder != null && level.players().stream().anyMatch(p -> !p.isSpectator() && p.distanceTo(holder) <= NEAR);
        if (since == null || since > now || near && now - since >= NOTE_EVERY) {
            store.get().setAloneSince(death.villager(), now);
            return false;
        }
        return !near && now - since >= DAY;
    }

    private void take(ServerLevel level, Death death) {
        long start = System.nanoTime();
        BlockPos outpost = level.findNearestMapStructure(HolderSet.direct(outpost(level)),
                new BlockPos(death.sceneX(), death.sceneY(), death.sceneZ()), SQUARES, false);
        long ms = (System.nanoTime() - start) / 1_000_000;
        if (outpost == null || Math.hypot(outpost.getX() - death.sceneX(), outpost.getZ() - death.sceneZ()) > RANGE) {
            none.add(death.villager());
            store.get().setAloneSince(death.villager(), level.getOverworldClockTime());
            Log.event("OUTPOST none near " + death.name() + ", looked for " + ms + " ms");
            return;
        }
        if (level.getEntity(death.holder()) instanceof Raider raider) emptyHand(raider);
        store.get().setDeath(death.heldBy(null).with(Death.State.TAKEN, outpost.getX(), outpost.getY(), outpost.getZ()));
        Log.event("OUTPOST the keepsake of " + death.name() + " went to " + outpost.toShortString() + ", looked for " + ms + " ms");
    }

    private static Holder<Structure> outpost(ServerLevel level) {
        return level.registryAccess().lookupOrThrow(Registries.STRUCTURE).getOrThrow(BuiltinStructures.PILLAGER_OUTPOST);
    }

    private static void emptyHand(Raider raider) {
        if (raider.getOffhandItem().is(ModItems.KEEPSAKE)) raider.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
    }

    /** A raider who wasn't loaded when the keepsake went to the outpost still has it in hand. */
    void loaded(Entity entity) {
        if (!(entity instanceof Raider raider) || store.get() == null) return;
        ItemStack held = raider.getOffhandItem();
        if (!held.is(ModItems.KEEPSAKE)) return;
        UUID dead = held.get(ModItems.VILLAGER);
        Death death = dead == null ? null : store.get().death(dead);
        if (death != null && !raider.getUUID().equals(death.holder())) emptyHand(raider);
    }

    // ---- At the outpost ----

    private void store(ServerLevel level, Death death) {
        BlockPos at = new BlockPos(death.x(), death.y(), death.z());
        if (!level.isLoaded(at)) return;
        BlockPos chest = chest(level, at);
        if (chest == null) chest = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at);
        if (!level.isLoaded(chest)) return;
        ItemStack keepsake = deeds.deaths.keepsakeOf(death);
        if (level.getBlockEntity(chest) instanceof Container container) {
            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                if (!container.getItem(slot).isEmpty()) continue;
                container.setItem(slot, keepsake);
                container.setChanged();
                store.get().setDeath(death.with(Death.State.OUTPOST, chest.getX(), chest.getY(), chest.getZ()));
                return;
            }
        }
        ItemEntity item = new ItemEntity(level, chest.getX() + 0.5, chest.getY() + 1, chest.getZ() + 0.5, keepsake);
        item.setUnlimitedLifetime();
        level.addFreshEntity(item);
        store.get().setDeath(death.with(Death.State.LOOSE, chest.getX(), chest.getY(), chest.getZ()));
    }

    /** Where the chest of the outpost that starts here is, or was. */
    private static BlockPos chest(ServerLevel level, BlockPos at) {
        StructureStart start = level.structureManager().getStartForStructure(outpost(level).value(), level.getChunk(at));
        if (start == null) return null;
        var tower = level.getStructureTemplateManager().get(TOWER);
        if (tower.isEmpty()) return null;
        for (StructurePiece piece : start.getPieces()) {
            if (!(piece instanceof PoolElementStructurePiece part) || !part.getElement().toString().contains("watchtower")) continue;
            var chests = tower.get().filterBlocks(part.getPosition(), new StructurePlaceSettings().setRotation(part.getRotation()), Blocks.CHEST);
            if (!chests.isEmpty()) return chests.get(0).pos();
        }
        return null;
    }

    /** Someone took it out, or broke the chest. */
    private void watch(ServerLevel level, Death death) {
        BlockPos chest = new BlockPos(death.x(), death.y(), death.z());
        if (!level.isLoaded(chest)) return;
        if (level.getBlockEntity(chest) instanceof Container container) {
            for (int slot = 0; slot < container.getContainerSize(); slot++) if (isOf(death, container.getItem(slot))) return;
        } else {
            List<ItemEntity> dropped = level.getEntitiesOfClass(ItemEntity.class, new AABB(chest).inflate(8, 24, 8), i -> isOf(death, i.getItem()));
            if (!dropped.isEmpty()) {
                dropped.forEach(ItemEntity::setUnlimitedLifetime);
                store.get().setDeath(death.with(Death.State.LOOSE));
                return;
            }
        }
        store.get().setDeath(death.with(Death.State.RECOVERED));
    }

    private static boolean isOf(Death death, ItemStack stack) {
        return stack.is(ModItems.KEEPSAKE) && death.villager().equals(stack.get(ModItems.VILLAGER));
    }
}
