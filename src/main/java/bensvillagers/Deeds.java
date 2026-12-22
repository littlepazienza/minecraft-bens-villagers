package bensvillagers;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;

/**
 * Keeps deeded beds and workstations for their owners.
 *
 * <p>The game gives each bed and workstation one claim ticket. Holding that ticket is enough
 * to keep other villagers out, and to stop villagers having a baby for that bed. Once a second
 * this makes sure each deed's ticket is held and its owner remembers the place, because
 * villagers forget one they fail to reach.
 *
 * <p>All of that is the work of a {@link Registrar}. Without one nearby the deeds stay written,
 * but nothing enforces them until another villager takes a Town Map.
 *
 * <p>{@link Rounds} brings new deeds to their owners, and {@link Census} keeps count of the beds.
 */
final class Deeds {
    private static final int CHECK_INTERVAL = 20;
    private static final int STUCK_CHECKS = 5;
    /** As far as the game lets a villager look for a bed. */
    private static final int BED_SEARCH = 48;
    /** Owners farther away keep their old place until they are brought near, rather than set off on a trek. */
    private static final double OWNER_RANGE = 128;
    /** How far from an office's registrar its Town Map can be. */
    private static final int OFFICE_RANGE = 8;
    private static final double SPARKLE_RANGE = 32;
    /** Checks, so about seconds, that deeded places sparkle after a deed book is taken in hand. */
    private static final int SPARKLE_CHECKS = 3;

    private final Supplier<VillageStore> store;
    final Census census;
    final Rounds rounds;
    final Walks walks;
    final Inspectors inspectors;
    final WitchDoctors doctors;
    final Deaths deaths;
    final Outposts outposts;
    private int ticks;
    /** For each player holding a deed book: whose name is in it, and for how many checks. */
    private final Map<UUID, Holding> holding = new HashMap<>();
    /** Beds marked as taken with nobody in them, and for how many checks in a row. */
    private final Map<BlockPos, Integer> stuckBeds = new HashMap<>();

    private record Holding(UUID villager, int checks) {}

    Deeds(Supplier<VillageStore> store) {
        this.store = store;
        this.census = new Census(store);
        this.rounds = new Rounds(store, census, this);
        this.walks = new Walks(this);
        this.inspectors = new Inspectors(store, this);
        this.doctors = new WitchDoctors(store, this);
        this.deaths = new Deaths(store, this);
        this.outposts = new Outposts(store, this);
    }

    /** In singleplayer this outlives the world. */
    void stop(ServerLevel level) {
        census.save(level);
        census.reset();
        rounds.reset();
        walks.reset();
        inspectors.reset();
        doctors.reset();
        outposts.reset();
        holding.clear();
    }

    // ---- Reading the book ----

    /**
     * Opens the book in vanilla's book screen. The book only reads the registrar's record: deeds
     * are written by the registrar alone.
     */
    InteractionResult read(Player player, Level level, InteractionHand hand) {
        if (player.isSpectator() || !player.getItemInHand(hand).is(ModItems.DEED_BOOK)) return InteractionResult.PASS;
        if (player instanceof ServerPlayer reader && BensVillagersServer.clientCompatible(reader.getUUID())) {
            BlockPos townMap = player.getItemInHand(hand).get(ModItems.TOWN_MAP);
            ServerPlayNetworking.send(reader, new OpenDeedBookPayload(pages(reader.level().getServer().overworld(), reader, townMap)));
        }
        return InteractionResult.SUCCESS;
    }

    boolean remove(ServerLevel level, Deed deed) {
        if (!store.get().removeDeed(deed)) return false;
        freeTicketIfUnused(level, deed);
        Log.event("DEED released " + deed.write());
        return true;
    }

    /** Hands a villager the deeds waiting for them. False if there are none. */
    boolean deliver(ServerLevel level, Villager villager) {
        boolean any = false;
        for (Deed deed : store.get().allDeeds()) {
            if (deed.delivered() || !villager.getUUID().equals(deed.owner()) || !store.get().setDeed(deed.deliver(), deed)) continue;
            enforce(level, deed.deliver(), villagers(level));
            Log.event("DEED delivered " + deed.write());
            any = true;
        }
        return any;
    }

    /**
     * A registrar writes a deed for a bed. Handed over at once to someone standing in front of
     * them; otherwise it waits in the book for their next visit, and the bed is held meanwhile.
     */
    boolean grant(ServerLevel level, Villager villager, BlockPos bed, boolean handedOver) {
        if (kindAt(level, bed) != Deed.Kind.BED && level.isLoaded(bed)
                || store.get().deedAt(bed.getX(), bed.getY(), bed.getZ()) != null
                || store.get().deedOf(villager.getUUID(), Deed.Kind.BED) != null) return false;
        Deed deed = new Deed(bed.getX(), bed.getY(), bed.getZ(), Deed.Kind.BED, villager.getUUID(), nameOf(villager), handedOver);
        if (!store.get().setDeed(deed, null)) return false;
        enforce(level, deed, villagers(level));
        Log.event("DEED granted " + deed.write());
        return true;
    }

    // ---- What the book says ----

    /**
     * What a deed book tells: the village of the Town Map it was written at, or for a book from
     * before books were written at one, the village the reader is in. Nothing of other villages.
     */
    private List<Component> pages(ServerLevel level, Player reader, BlockPos townMap) {
        Settlement village = townMap != null ? census.at(level, townMap.getX() + 0.5, townMap.getZ() + 0.5)
                : census.at(level, reader.getX(), reader.getZ());
        List<List<Component>> blocks = new ArrayList<>();
        List<Component> keepers = new ArrayList<>();
        keepers.add(Component.translatable("item.bens-villagers.deed_book").withStyle(ChatFormatting.BOLD));
        for (Registrar registrar : store.get().allRegistrars()) {
            if (village == null || !village.includes(registrar.x(), registrar.z())) continue;
            keepers.add(Component.translatable("deed.bens-villagers.kept_by", registrar.name()));
        }
        if (keepers.size() == 1) {
            keepers.add(Component.translatable("deed.bens-villagers.no_registrar").withStyle(ChatFormatting.DARK_RED));
        }
        blocks.add(keepers);
        if (village == null) return DeedPages.of(blocks);
        addNews(village, keepers, blocks);

        // By owner, in the order of their names; reserved places last.
        Map<UUID, List<Component>> byOwner = new HashMap<>();
        List<List<Component>> owners = new ArrayList<>();
        List<Component> reserved = new ArrayList<>();
        reserved.add(Component.translatable("deed.bens-villagers.reserved").withStyle(ChatFormatting.UNDERLINE));
        long today = Rounds.day(level);
        for (Deed deed : store.get().allDeeds()) {
            if (!village.includes(deed.x(), deed.z())) continue;
            List<Component> block = deed.owner() == null ? reserved : byOwner.get(deed.owner());
            if (block == null) {
                Villager owner = find(level, deed.owner());
                block = new ArrayList<>();
                block.add(Component.literal(owner != null ? nameOf(owner) : deed.name()).withStyle(ChatFormatting.UNDERLINE));
                Resident resident = store.get().resident(deed.owner());
                if (resident != null && resident.seen() >= 0) block.add(seen(today - resident.seen()));
                byOwner.put(deed.owner(), block);
                owners.add(block);
            }
            block.add(describe(level, deed));
            if (!deed.delivered()) {
                block.add(Component.translatable("deed.bens-villagers.on_its_way").withStyle(ChatFormatting.DARK_GREEN));
            }
        }
        owners.sort(Comparator.comparing(block -> block.getFirst().getString(), String.CASE_INSENSITIVE_ORDER));
        blocks.addAll(owners);
        if (reserved.size() > 1) blocks.add(reserved);
        blocks.addAll(deaths.pages(village));
        return DeedPages.of(blocks);
    }

    /** How many villagers and beds there are, and who needs help, with where to find them. */
    private void addNews(Settlement village, List<Component> count, List<List<Component>> blocks) {
        List<Resident> living = census.residents(village).stream().filter(r -> !r.dead())
                .sorted(Comparator.comparing(Resident::name, String.CASE_INSENSITIVE_ORDER)).toList();
        count.add(Component.translatable("deed.bens-villagers.villagers", living.size()));
        count.add(Component.translatable("deed.bens-villagers.beds", village.beds().size()));
        List<Component> homeless = new ArrayList<>(), unreached = new ArrayList<>();
        homeless.add(Component.translatable("deed.bens-villagers.homeless").withStyle(ChatFormatting.UNDERLINE));
        unreached.add(Component.translatable("deed.bens-villagers.unreached").withStyle(ChatFormatting.UNDERLINE));
        for (Resident r : living) {
            Component line = Component.translatable("deed.bens-villagers.place", r.name(), r.x(), r.y(), r.z());
            if (census.isHomeless(r)) homeless.add(line);
            if (rounds.wasNotReached(r.id())) unreached.add(line);
        }
        if (homeless.size() > 1) blocks.add(homeless);
        if (unreached.size() > 1) blocks.add(unreached);
    }

    private static Component seen(long days) {
        return days <= 0 ? Component.translatable("deed.bens-villagers.seen_today")
                : days == 1 ? Component.translatable("deed.bens-villagers.seen_yesterday")
                : Component.translatable("deed.bens-villagers.seen_days_ago", days);
    }

    /** What and where a deeded place is, in gray while nobody keeps the deed. */
    private Component describe(ServerLevel level, Deed deed) {
        BlockPos pos = posOf(deed);
        Component what = deed.kind() == Deed.Kind.BED ? Component.translatable("deed.bens-villagers.bed")
                : level.isLoaded(pos) ? level.getBlockState(pos).getBlock().getName()
                : Component.translatable("deed.bens-villagers.workstation");
        MutableComponent line = Component.translatable("deed.bens-villagers.place", what, deed.x(), deed.y(), deed.z());
        return hasRegistrar(pos) ? line : line.withStyle(ChatFormatting.GRAY);
    }

    // ---- Registrars ----

    private boolean hasRegistrar(BlockPos pos) {
        return store.get().allRegistrars().stream().anyMatch(r -> r.keeps(pos.getX(), pos.getZ()));
    }

    /** Whether deeds count here. A Town Map needs no registrar: its deed is how one is appointed. */
    private boolean isKept(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).is(ModBlocks.TOWN_MAP) || hasRegistrar(pos);
    }

    private void updateRegistrars(ServerLevel level, List<Villager> villagers) {
        for (Villager villager : villagers) {
            if (RegistrarOffices.isFounder(villager)) takeOffice(level, villager);
            BlockPos map = townMapOf(level, villager);
            if (map == null) continue;
            store.get().setRegistrar(new Registrar(villager.getUUID(), map.getX(), map.getY(), map.getZ(), nameOf(villager)));
        }
        for (Registrar registrar : store.get().allRegistrars()) {
            Villager villager = find(level, registrar.villager());
            BlockPos map = new BlockPos(registrar.x(), registrar.y(), registrar.z());
            boolean quit = villager != null ? townMapOf(level, villager) == null
                    : level.isLoaded(map) && !level.getBlockState(map).is(ModBlocks.TOWN_MAP);
            if (quit && store.get().removeRegistrar(registrar.villager())) {
                census.vacate(registrar, level.getGameTime());
                Log.event("REGISTRAR gone: " + registrar.name() + " at " + map.toShortString());
            }
        }
    }

    /** The villager an office is built with starts work at its Town Map, before anyone else can take it. */
    private void takeOffice(ServerLevel level, Villager villager) {
        if (villager.isBaby() || !isUnemployed(villager) || villager.getBrain().hasMemoryValue(MemoryModuleType.JOB_SITE)) return;
        Optional<BlockPos> map = level.getPoiManager().take(type -> type.is(ModVillagers.WORKPLACE), (type, pos) -> true,
                villager.blockPosition(), OFFICE_RANGE);
        if (map.isEmpty()) return;
        villager.setVillagerData(villager.getVillagerData().withProfession(level.registryAccess(), ModVillagers.REGISTRAR));
        villager.refreshBrain(level);
        villager.getBrain().setMemory(MemoryModuleType.JOB_SITE, GlobalPos.of(level.dimension(), map.get()));
        Log.event("REGISTRAR started at the office: " + nameOf(villager) + " at " + map.get().toShortString());
    }

    /** The Town Map a villager works at, or null if they are no registrar. */
    private static BlockPos townMapOf(ServerLevel level, Villager villager) {
        if (!villager.getVillagerData().profession().is(ModVillagers.REGISTRAR)) return null;
        return villager.getBrain().getMemory(MemoryModuleType.JOB_SITE)
                .filter(site -> site.dimension() == level.dimension()).map(GlobalPos::pos).orElse(null);
    }

    /**
     * A villager died or turned into something else. As with a pet, players nearby are told when a
     * registrar is lost. Anyone else's death comes out through the registrar.
     */
    void lost(LivingEntity entity) {
        if (!(entity instanceof Villager villager) || !(villager.level() instanceof ServerLevel level)
                || store.get() == null) return;
        loseTownMap(level, villager);
        census.gone(villager.getUUID(), nameOf(villager));
        Registrar registrar = store.get().allRegistrars().stream()
                .filter(r -> r.villager().equals(villager.getUUID())).findFirst().orElse(null);
        boolean wasRegistrar = registrar != null && store.get().removeRegistrar(villager.getUUID());
        if (wasRegistrar) {
            census.vacate(registrar, level.getGameTime());
            Log.event("REGISTRAR lost: " + nameOf(villager));
        }
        if (wasRegistrar) tellNearby(level, villager);
    }

    private void tellNearby(ServerLevel level, Villager villager) {
        Component message = villager.getCombatTracker().getDeathMessage();
        // The Town Map's name for them, in place of their profession.
        String given = store.get().villagerName(villager.getUUID());
        if (given != null && !given.isEmpty()
                && message.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t
                && t.getArgs().length > 0) {
            Object[] args = t.getArgs().clone();
            args[0] = Component.literal(given);
            message = Component.translatable(t.getKey(), args);
        }
        for (ServerPlayer player : level.players()) {
            if (player.distanceTo(villager) <= Registrar.REACH) player.sendSystemMessage(message);
        }
    }

    private void loseTownMap(ServerLevel level, Villager villager) {
        // Otherwise their deed would keep the next registrar out.
        Deed job = store.get().deedOf(villager.getUUID(), Deed.Kind.JOB);
        if (job != null && level.getBlockState(posOf(job)).is(ModBlocks.TOWN_MAP) && store.get().removeDeed(job)) {
            GlobalPos map = GlobalPos.of(level.dimension(), posOf(job));
            for (MemoryModuleType<GlobalPos> memory : memories(Deed.Kind.JOB)) forget(villager, memory, map);
            freeTicketIfUnused(level, job);
        }
    }

    // ---- Keeping deeds ----

    void tick(ServerLevel level) {
        boolean second = ++ticks >= CHECK_INTERVAL;
        if (second) {
            ticks = 0;
            check(level);
        }
        rounds.tick(level, second);
        inspectors.tick(level, second);
        walks.tick(level);
        doctors.tick(level, second);
        if (second) {
            outposts.tick(level);
            deaths.tick(level);
        }
    }

    /** Whether a villager holds the deed to a place, in a village where deeds count. */
    boolean isTheirs(ServerLevel level, UUID villager, BlockPos place) {
        Deed deed = store.get().deedAt(place.getX(), place.getY(), place.getZ());
        return deed != null && deed.delivered() && villager.equals(deed.owner()) && isKept(level, place);
    }

    private void check(ServerLevel level) {
        List<Villager> villagers = villagers(level);
        for (Villager villager : villagers) forgetBrokenBed(level, villager);
        updateRegistrars(level, villagers);
        census.update(level, villagers, this);
        List<Deed> deeds = store.get().allDeeds();
        clearStuckBeds(level, villagers, deeds);
        if (deeds.isEmpty()) return;
        for (Deed deed : deeds) {
            BlockPos pos = posOf(deed);
            if (!level.isLoaded(pos)) continue;
            Villager owner = find(level, deed.owner());
            boolean gone = kindAt(level, pos) != deed.kind();
            if (gone || (deed.kind() == Deed.Kind.JOB && owner != null && !canWorkAt(owner, pos))) {
                if (store.get().removeDeed(deed)) freeTicketIfUnused(level, deed);
            } else if (deed.kind() == Deed.Kind.BED && deed.owner() != null && census.isOutOfTown(level, pos)) {
                // From before trial chambers were told apart from the village above.
                if (owner != null) forget(owner, MemoryModuleType.HOME, GlobalPos.of(level.dimension(), pos));
                remove(level, deed);
            } else if (isKept(level, pos)) {
                enforce(level, deed, villagers);
            } else if (deed.owner() == null || owner != null) {
                // Nobody keeps it, so a place nobody uses is free again. Whether an owner who isn't
                // loaded still uses theirs can't be known, so that one stays taken.
                freeTicketIfUnused(level, pos, deed.kind());
            }
        }
        for (ServerPlayer player : level.players()) showDeeds(level, player, deeds);
    }

    /**
     * The game only lets villagers notice that their bed is gone once they are near it. Until then
     * they would count as having one, and the registrar could not give them another.
     */
    private static void forgetBrokenBed(ServerLevel level, Villager villager) {
        BlockPos home = Census.homeOf(level, villager);
        if (home != null && level.isLoaded(home) && kindAt(level, home) != Deed.Kind.BED) {
            forget(villager, MemoryModuleType.HOME, GlobalPos.of(level.dimension(), home));
        }
    }

    /** The beds in a village that someone would use: those with a deed or a sleeper, and those near anyone without a bed. */
    private void clearStuckBeds(ServerLevel level, List<Villager> villagers, List<Deed> deeds) {
        Set<BlockPos> wanted = new HashSet<>();
        for (Deed deed : deeds) if (deed.kind() == Deed.Kind.BED && isKept(level, posOf(deed))) wanted.add(posOf(deed));
        for (Villager villager : villagers) {
            if (census.of(level, villager) == null) continue;
            BlockPos home = Census.homeOf(level, villager);
            if (home != null) {
                wanted.add(home);
                continue;
            }
            level.getPoiManager().getInRange(type -> type.is(PoiTypes.HOME), villager.blockPosition(), BED_SEARCH,
                    PoiManager.Occupancy.ANY).forEach(bed -> wanted.add(bed.getPos()));
        }
        stuckBeds.keySet().retainAll(wanted);
        for (BlockPos bed : wanted) if (level.isLoaded(bed)) clearIfStuck(level, bed);
    }

    /**
     * A bed stays marked as taken when its sleeper was lost without getting up, as in a world copied
     * while everyone slept. The game never clears that, and the owner would stand beside it all night.
     */
    private void clearIfStuck(ServerLevel level, BlockPos bed) {
        BlockState state = level.getBlockState(bed);
        boolean stuck = state.getValueOrElse(BlockStateProperties.OCCUPIED, false) && level.isPositionEntityTicking(bed)
                && level.getEntitiesOfClass(LivingEntity.class, new AABB(bed).inflate(3),
                        e -> e.getSleepingPos().filter(bed::equals).isPresent()).isEmpty();
        if (!stuck) {
            stuckBeds.remove(bed);
        } else if (stuckBeds.merge(bed, 1, Integer::sum) >= STUCK_CHECKS) {
            // Not at once: whoever sleeps in it may load a moment after the bed.
            stuckBeds.remove(bed);
            level.setBlockAndUpdate(bed, state.setValue(BlockStateProperties.OCCUPIED, false));
            Log.event("DEED bed at " + bed.toShortString() + " was taken with nobody in it: cleared");
        }
    }

    private static void enforce(ServerLevel level, Deed deed, List<Villager> villagers) {
        BlockPos pos = posOf(deed);
        GlobalPos place = GlobalPos.of(level.dimension(), pos);
        Villager owner = null;
        for (Villager villager : villagers) {
            if (villager.getUUID().equals(deed.owner())) owner = villager;
            else for (MemoryModuleType<GlobalPos> memory : memories(deed.kind())) forget(villager, memory, place);
        }
        if (owner != null && deed.delivered() && owner.blockPosition().closerThan(pos, OWNER_RANGE)) settle(owner, deed.kind(), place);
        // Does nothing when the ticket is already held.
        level.getPoiManager().take(type -> true, (type, at) -> at.equals(pos), pos, 1);
    }

    private static void settle(Villager owner, Deed.Kind kind, GlobalPos place) {
        Brain<Villager> brain = owner.getBrain();
        MemoryModuleType<GlobalPos> settled = kind == Deed.Kind.BED ? MemoryModuleType.HOME : MemoryModuleType.JOB_SITE;
        if (brain.isMemoryValue(settled, place)) return;
        brain.getMemory(settled).ifPresent(old -> forget(owner, settled, old));
        if (kind == Deed.Kind.BED) {
            brain.setMemory(MemoryModuleType.HOME, place);
            return;
        }
        // As in vanilla, they walk to the workstation and take the job on arrival.
        if (owner.isBaby() || brain.isMemoryValue(MemoryModuleType.POTENTIAL_JOB_SITE, place)) return;
        brain.getMemory(MemoryModuleType.POTENTIAL_JOB_SITE)
                .ifPresent(old -> forget(owner, MemoryModuleType.POTENTIAL_JOB_SITE, old));
        if (!isUnemployed(owner) && !holdsJob(owner, place.pos())) {
            // The game would do this a moment later, which is long enough to take the old job again.
            ServerLevel level = (ServerLevel) owner.level();
            owner.setVillagerData(owner.getVillagerData().withProfession(level.registryAccess(), VillagerProfession.NONE));
            owner.refreshBrain(level);
        }
        owner.getBrain().setMemory(MemoryModuleType.POTENTIAL_JOB_SITE, place);
    }

    /** Drops a villager's claim on a place, if that is the one they remember. */
    static void forget(Villager villager, MemoryModuleType<GlobalPos> memory, GlobalPos place) {
        if (!villager.getBrain().isMemoryValue(memory, place)) return;
        villager.releasePoi(memory);
        villager.getBrain().eraseMemory(memory);
    }

    /** After a deed ends: lets others claim the place, unless someone still lives or works there. */
    private void freeTicketIfUnused(ServerLevel level, Deed deed) {
        if (store.get().deedAt(deed.x(), deed.y(), deed.z()) != null) return;
        freeTicketIfUnused(level, posOf(deed), deed.kind());
    }

    private static void freeTicketIfUnused(ServerLevel level, BlockPos pos, Deed.Kind kind) {
        GlobalPos place = GlobalPos.of(level.dimension(), pos);
        for (Villager villager : villagers(level)) {
            for (MemoryModuleType<GlobalPos> memory : memories(kind)) {
                if (villager.getBrain().isMemoryValue(memory, place)) return;
            }
        }
        PoiManager places = level.getPoiManager();
        if (places.exists(pos, type -> true)) places.release(pos);
    }

    /**
     * When a deed book is taken in hand, deeded places nearby sparkle for a moment: green for the
     * villager written in it, orange for others.
     */
    private void showDeeds(ServerLevel level, ServerPlayer player, List<Deed> deeds) {
        ItemStack held = player.getMainHandItem().is(ModItems.DEED_BOOK) ? player.getMainHandItem() : player.getOffhandItem();
        if (!held.is(ModItems.DEED_BOOK)) {
            holding.remove(player.getUUID());
            return;
        }
        UUID villager = held.get(ModItems.VILLAGER);
        Holding before = holding.get(player.getUUID());
        int checks = before != null && Objects.equals(before.villager(), villager) ? before.checks() + 1 : 1;
        holding.put(player.getUUID(), new Holding(villager, checks));
        if (checks > SPARKLE_CHECKS) return;
        for (Deed deed : deeds) {
            if (!posOf(deed).closerThan(player.blockPosition(), SPARKLE_RANGE)) continue;
            boolean same = Objects.equals(deed.owner(), villager);
            level.sendParticles(player, same ? ParticleTypes.HAPPY_VILLAGER : ParticleTypes.WAX_ON, false, false,
                    deed.x() + 0.5, deed.y() + 0.9, deed.z() + 0.5, 5, 0.3, 0.2, 0.3, 0);
        }
    }

    // ---- What is where ----

    private static Deed.Kind kindAt(Level level, BlockPos pos) {
        Optional<Holder<PoiType>> type = PoiTypes.forState(level.getBlockState(pos));
        if (type.isEmpty()) return null;
        if (type.get().is(PoiTypes.HOME)) return Deed.Kind.BED;
        return VillagerProfession.ALL_ACQUIRABLE_JOBS.test(type.get()) ? Deed.Kind.JOB : null;
    }

    private static boolean isUnemployed(Villager villager) {
        return villager.getVillagerData().profession().is(VillagerProfession.NONE);
    }

    private static boolean holdsJob(Villager villager, BlockPos pos) {
        return PoiTypes.forState(villager.level().getBlockState(pos))
                .filter(villager.getVillagerData().profession().value().heldJobSite()).isPresent();
    }

    /** Vanilla's rule: a nitwit never works, and someone who has traded keeps their profession for life. */
    private static boolean canWorkAt(Villager villager, BlockPos pos) {
        if (villager.getVillagerData().profession().is(VillagerProfession.NITWIT)) return false;
        return isUnemployed(villager) || holdsJob(villager, pos)
                || (villager.getVillagerXp() == 0 && villager.getVillagerData().level() <= 1);
    }

    private static List<MemoryModuleType<GlobalPos>> memories(Deed.Kind kind) {
        return kind == Deed.Kind.BED ? List.of(MemoryModuleType.HOME)
                : List.of(MemoryModuleType.JOB_SITE, MemoryModuleType.POTENTIAL_JOB_SITE);
    }

    static List<Villager> villagers(ServerLevel level) {
        List<Villager> all = new ArrayList<>();
        level.getEntities(EntityTypeTest.forClass(Villager.class), Villager::isAlive, all);
        return all;
    }

    static Villager find(ServerLevel level, UUID id) {
        return id != null && level.getEntity(id) instanceof Villager v && v.isAlive() ? v : null;
    }

    /** The name given in the Town Map, else a name tag's, else the profession. */
    String nameOf(Villager villager) {
        String given = store.get().villagerName(villager.getUUID());
        return given != null && !given.isEmpty() ? given : villager.getName().getString();
    }

    private static BlockPos posOf(Deed deed) {
        return new BlockPos(deed.x(), deed.y(), deed.z());
    }
}
