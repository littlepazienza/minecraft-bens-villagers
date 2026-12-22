package bensvillagers;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

/**
 * The inspectors, who work at a cello. By day one walks to where someone died, looks around,
 * and the book tells how it happened. Of someone who drowned he follows the bank, the way the
 * water went, until he knows where they lie. For a gold ingot he gives his report of one death, once to each player.
 */
final class Inspectors {
    private static final float SPEED = 0.6f;
    /** How near he goes to where it happened, and to water, where that is nearer the bank. */
    private static final double SCENE_REACH = 3, WATER_REACH = 8;
    /** He knows where remains lie once he is this close, sideways: about across a river. */
    private static final double SIGHT = 12;
    private static final int LOOK_TICKS = 200, STEP_TICKS = 50, BANK_EVERY = 8;
    /** How long a death he got nowhere with waits for another try. */
    private static final int LATER = 24000;
    /** How far a turned villager or a killer goes before the place in the book is brought up to date. */
    private static final double MOVED = 16;
    /** As long as a piglin looks at gold. */
    private static final int ADMIRE_TICKS = 120;
    private static final double GOLD_RANGE = 1.5, THROW_RANGE = 16;
    /** As a piglin: how far he goes for gold, how long he tries, and how long he then leaves it alone. */
    private static final double GOLD_SIGHT = 9;
    private static final int FETCH_TICKS = 200, LOOK_EVERY = 10;
    private static final float FETCH_SPEED = 0.7f;

    /** @param giver the player who gets the report, or null if that isn't known any more: they get the gold back */
    private record Bribe(UUID giver, long until) {}

    /** Gold on the ground that he is on his way to. */
    private record Fetch(ItemEntity gold, WalkTarget target, long until) {}

    private static final class Case {
        final UUID dead;
        long lookUntil, stepAt;
        List<BlockPos> bank;
        int next;

        Case(UUID dead) {
            this.dead = dead;
        }
    }

    private final Supplier<VillageStore> store;
    private final Deeds deeds;
    private final Map<UUID, Case> cases = new HashMap<>();
    private final Map<UUID, Long> later = new HashMap<>();
    private final Map<UUID, Bribe> bribes = new HashMap<>();
    private final Map<UUID, Fetch> fetches = new HashMap<>();
    /** Gold that couldn't be got to, and until when it is left alone. */
    private final Map<UUID, Long> outOfReach = new HashMap<>();
    private Set<UUID> inspectors = Set.of();
    /** Just done with a case: on to the next one from there, if there is one. */
    private final Set<UUID> free = new HashSet<>();

    Inspectors(Supplier<VillageStore> store, Deeds deeds) {
        this.store = store;
        this.deeds = deeds;
    }

    void reset() {
        cases.clear();
        later.clear();
        bribes.clear();
        fetches.clear();
        outOfReach.clear();
        free.clear();
        inspectors = Set.of();
    }

    boolean isUnderWay(Villager villager) {
        return cases.containsKey(villager.getUUID());
    }

    void tick(ServerLevel level, boolean second) {
        if (second) {
            Set<UUID> now = new HashSet<>();
            for (Villager villager : Deeds.villagers(level)) if (celloOf(level, villager) != null) now.add(villager.getUUID());
            inspectors = now;
            cases.keySet().retainAll(now);
            fetches.keySet().retainAll(now);
            outOfReach.values().removeIf(until -> level.getGameTime() >= until);
            for (UUID id : List.copyOf(bribes.keySet())) {
                if (now.contains(id)) continue;
                Villager former = Deeds.find(level, id); // lost the job with the gold in hand: gives it back
                if (former != null) admire(level, former, new Bribe(bribes.get(id).giver(), 0));
                else bribes.remove(id);
            }
            later.values().removeIf(until -> level.getGameTime() >= until);
            track(level);
        }
        for (UUID id : inspectors) {
            Villager villager = Deeds.find(level, id);
            if (villager != null) step(level, villager, second);
        }
    }

    // ---- Investigating ----

    private void step(ServerLevel level, Villager villager, boolean second) {
        Brain<Villager> brain = villager.getBrain();
        Bribe bribe = bribes.get(villager.getUUID());
        if (bribe == null && villager.getMainHandItem().is(Items.GOLD_INGOT)) {
            // The world was closed while he held it.
            bribe = new Bribe(null, level.getGameTime() + ADMIRE_TICKS);
            bribes.put(villager.getUUID(), bribe);
        }
        if (bribe != null) {
            admire(level, villager, bribe);
            return;
        }
        if (goForGold(level, villager)) return;
        if (villager.isSleeping() || brain.isActive(Activity.REST)) {
            end(villager); // and takes it up again in the morning
            return;
        }
        // Whoever flees or hides goes on afterwards.
        if (villager.isTrading() || !brain.isActive(Activity.WORK) && !brain.isActive(Activity.MEET) && !brain.isActive(Activity.IDLE)) return;
        Case open = cases.get(villager.getUUID());
        if (open == null) {
            if (!second && !free.remove(villager.getUUID())) return;
            Death death = choose(level, villager);
            if (death == null) {
                end(villager);
                return;
            }
            open = new Case(death.villager());
            cases.put(villager.getUUID(), open);
            Log.event("INSPECTOR " + deeds.nameOf(villager) + " looks into the death of " + death.name());
        }
        Death death = store.get().death(open.dead);
        if (death == null || !needsLookingInto(level, death)) {
            end(villager);
            return;
        }
        if (!villager.getMainHandItem().is(Items.SPYGLASS)) {
            villager.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.SPYGLASS));
            villager.setDropChance(EquipmentSlot.MAINHAND, 0);
        }
        long now = level.getGameTime();
        if (open.bank != null) {
            followBank(level, villager, open, death);
        } else if (open.lookUntil > 0) {
            if (now >= open.lookUntil) solve(level, villager, open, death);
            else if (now >= open.stepAt) {
                open.stepAt = now + STEP_TICKS;
                lookAround(level, villager, scene(death));
            }
        } else {
            switch (deeds.walks.send(level, villager, scene(death), reach(death), SPEED)) {
                case THERE -> open.lookUntil = now + LOOK_TICKS;
                case NO_WAY -> putOff(level, villager, death);
                case ON_THE_WAY -> {}
            }
        }
    }

    /** The oldest death that still has something to find out, that he can get to and nobody else is at. */
    private Death choose(ServerLevel level, Villager villager) {
        BlockPos cello = celloOf(level, villager);
        if (cello == null) return null;
        Set<UUID> taken = new HashSet<>();
        for (Case open : cases.values()) taken.add(open.dead);
        return store.get().allDeaths().stream()
                .filter(d -> needsLookingInto(level, d) && !later.containsKey(d.villager()) && !taken.contains(d.villager())
                        && Drift.away(cello, scene(d)) <= Registrar.REACH)
                .min(Comparator.comparingLong(Death::day)).orElse(null);
    }

    /** Someone the registrar hasn't missed yet is missed by the inspector the day after. */
    private static boolean needsLookingInto(ServerLevel level, Death death) {
        return death.state() != Death.State.BACK && (!death.known() || death.lost() || !death.noted())
                && (death.noted() || death.day() < Rounds.day(level));
    }

    private static BlockPos scene(Death death) {
        return new BlockPos(death.sceneX(), death.sceneY(), death.sceneZ());
    }

    private static double reach(Death death) {
        return death.cause() == Death.Cause.DROWNED ? WATER_REACH : SCENE_REACH;
    }

    private static void lookAround(ServerLevel level, Villager villager, BlockPos scene) {
        for (int i = 0; i < 10; i++) {
            BlockPos spot = scene.offset(level.getRandom().nextInt(9) - 4, 0, level.getRandom().nextInt(9) - 4);
            for (int dy = 2; dy >= -2; dy--) {
                BlockPos at = spot.above(dy);
                if (!Rounds.standable(level, at)) continue;
                villager.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(at, 0.4f, 0));
                return;
            }
        }
    }

    private void solve(ServerLevel level, Villager villager, Case open, Death death) {
        if (!death.noted()) deeds.rounds.bury(level, death.villager());
        Death now = store.get().death(death.villager()).markNoted().markKnown();
        store.get().setDeath(now);
        Log.event("INSPECTOR " + deeds.nameOf(villager) + " found out about " + now.name() + ": " + now.cause());
        level.playSound(null, villager.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 1f, 1f);
        if (now.lost()) open.bank = Drift.way(level, scene(now), new BlockPos(now.x(), now.y(), now.z()), BANK_EVERY);
        else end(villager);
    }

    /** Along the water, point by point; one he can't get to is passed over. */
    private void followBank(ServerLevel level, Villager villager, Case open, Death death) {
        if (Drift.away(villager.blockPosition(), new BlockPos(death.x(), death.y(), death.z())) <= SIGHT) {
            store.get().setDeath(death.markFound());
            Log.event("INSPECTOR " + deeds.nameOf(villager) + " found the remains of " + death.name());
            level.playSound(null, villager.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 1f, 1f);
            end(villager);
        } else if (open.next >= open.bank.size()) {
            putOff(level, villager, death);
        } else if (deeds.walks.send(level, villager, open.bank.get(open.next), WATER_REACH, SPEED) != Walks.Going.ON_THE_WAY) {
            open.next++;
        }
    }

    private void putOff(ServerLevel level, Villager villager, Death death) {
        Log.event("INSPECTOR " + deeds.nameOf(villager) + " can't get to where " + death.name() + " is");
        later.put(death.villager(), level.getGameTime() + LATER);
        end(villager);
    }

    private void end(Villager villager) {
        if (cases.remove(villager.getUUID()) != null) {
            free.add(villager.getUUID());
            villager.getBrain().eraseMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE);
        }
        if (villager.getMainHandItem().is(Items.SPYGLASS)) villager.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
    }

    // ---- What he does for a player ----

    /** A gold ingot buys a report. He looks it over first, as a piglin does, and throws the report. */
    InteractionResult hand(ServerLevel level, Player player, Villager villager) {
        ItemStack handed = player.getMainHandItem();
        if (!handed.is(Items.GOLD_INGOT)) return InteractionResult.PASS;
        BlockPos cello = celloOf(level, villager);
        if (cello == null || villager.isBaby() || villager.isSleeping()) return InteractionResult.PASS;
        if (bribes.containsKey(villager.getUUID())) return InteractionResult.SUCCESS;
        if (nextReport(player.getUUID(), cello) == null) {
            villager.setUnhappyCounter(40);
            level.playSound(null, villager.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.NEUTRAL, 1f, 1f);
            return InteractionResult.SUCCESS;
        }
        handed.consume(1, player);
        accept(level, villager, player.getUUID());
        return InteractionResult.SUCCESS;
    }

    private void accept(ServerLevel level, Villager villager, UUID giver) {
        villager.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.GOLD_INGOT));
        villager.setGuaranteedDrop(EquipmentSlot.MAINHAND);
        bribes.put(villager.getUUID(), new Bribe(giver, level.getGameTime() + ADMIRE_TICKS));
        level.playSound(null, villager.blockPosition(), SoundEvents.VILLAGER_TRADE, SoundSource.NEUTRAL, 1f, 1f);
    }

    /**
     * Gold a player threw he walks to, as a piglin does, if he has a report for them.
     *
     * @return whether he is busy with it
     */
    private boolean goForGold(ServerLevel level, Villager villager) {
        UUID id = villager.getUUID();
        Brain<Villager> brain = villager.getBrain();
        BlockPos cello = celloOf(level, villager);
        if (cello == null || villager.isSleeping() || villager.isTrading() || !brain.isActive(Activity.WORK)
                && !brain.isActive(Activity.MEET) && !brain.isActive(Activity.IDLE) && !brain.isActive(Activity.REST)) {
            fetches.remove(id);
            return false;
        }
        long now = level.getGameTime();
        Fetch fetch = fetches.get(id);
        if (fetch == null) {
            if (now % LOOK_EVERY != 0) return false;
            ItemEntity gold = goldFor(level, villager, cello);
            if (gold == null) return false;
            fetch = new Fetch(gold, new WalkTarget(gold, FETCH_SPEED, 0), now + FETCH_TICKS);
            fetches.put(id, fetch);
        }
        ItemEntity gold = fetch.gold();
        if (!isBribe(gold, cello)) {
            fetches.remove(id);
            return false;
        }
        villager.getLookControl().setLookAt(gold);
        if (!gold.getBoundingBox().intersects(villager.getBoundingBox().inflate(GOLD_RANGE))) {
            if (now >= fetch.until()) {
                fetches.remove(id);
                outOfReach.put(gold.getUUID(), now + FETCH_TICKS);
                brain.eraseMemory(MemoryModuleType.WALK_TARGET);
                return false;
            }
            brain.setMemory(MemoryModuleType.WALK_TARGET, fetch.target());
            brain.eraseMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE);
            return true;
        }
        if (gold.hasPickUpDelay()) return true; // only just thrown
        fetches.remove(id);
        UUID giver = gold.getOwner().getUUID();
        villager.take(gold, 1);
        ItemStack left = gold.getItem().copy();
        left.shrink(1);
        if (left.isEmpty()) gold.discard();
        else gold.setItem(left);
        accept(level, villager, giver);
        return true;
    }

    private ItemEntity goldFor(ServerLevel level, Villager villager, BlockPos cello) {
        return level.getEntitiesOfClass(ItemEntity.class, villager.getBoundingBox().inflate(GOLD_SIGHT),
                        gold -> gold.closerThan(villager, GOLD_SIGHT) && !outOfReach.containsKey(gold.getUUID())
                                && isBribe(gold, cello) && villager.hasLineOfSight(gold)).stream()
                .min(Comparator.comparingDouble(villager::distanceToSqr)).orElse(null);
    }

    /** Whether it is gold from a player who has a report to get for it. */
    private boolean isBribe(ItemEntity gold, BlockPos cello) {
        return gold.isAlive() && gold.getItem().is(Items.GOLD_INGOT) && gold.getOwner() instanceof Player player
                && nextReport(player.getUUID(), cello) != null;
    }

    /** Stands and looks at the gold; then the report flies. */
    private void admire(ServerLevel level, Villager villager, Bribe bribe) {
        villager.getNavigation().stop();
        villager.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        Player giver = bribe.giver() == null ? null : level.getPlayerByUUID(bribe.giver());
        if (giver != null && giver.distanceTo(villager) > THROW_RANGE) giver = null;
        if (giver != null) villager.getLookControl().setLookAt(giver);
        if (level.getGameTime() < bribe.until()) return;
        bribes.remove(villager.getUUID());
        BlockPos cello = celloOf(level, villager);
        Death death = cello == null || bribe.giver() == null ? null : nextReport(bribe.giver(), cello);
        ItemStack out = death == null ? new ItemStack(Items.GOLD_INGOT) : report(level, follow(level, death, 1), cello);
        boolean onCase = cases.containsKey(villager.getUUID());
        villager.setItemSlot(EquipmentSlot.MAINHAND, onCase ? new ItemStack(Items.SPYGLASS) : ItemStack.EMPTY);
        villager.setDropChance(EquipmentSlot.MAINHAND, 0);
        BehaviorUtils.throwItem(villager, out, (giver != null ? giver.position() : villager.position().add(villager.getLookAngle())).add(0, 1, 0));
        if (death == null) return;
        store.get().setSoldTo(death.villager(), bribe.giver());
        level.playSound(null, villager.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 1f, 1f);
        Log.event("INSPECTOR " + deeds.nameOf(villager) + " gave a report of " + death.name());
    }

    /**
     * The latest death this player has no report of. Someone the water took isn't sold before he
     * knows where they lie, as there is only the one report.
     */
    private Death nextReport(UUID player, BlockPos cello) {
        return Deaths.latestFirst(store.get().allDeaths()).stream()
                .filter(d -> d.noted() && d.known() && !d.lost() && Drift.away(cello, scene(d)) <= Registrar.REACH
                        && !store.get().isSoldTo(d.villager(), player)).findFirst().orElse(null);
    }

    private ItemStack report(ServerLevel level, Death death, BlockPos cello) {
        ItemStack report = new ItemStack(ModItems.CASE_REPORT);
        Component title = deeds.deaths.caseTitle(level, death);
        report.set(ModItems.REPORT, page(death, title, cello));
        report.set(DataComponents.ITEM_NAME, title);
        // As a book has its author under the title.
        report.set(DataComponents.LORE, new ItemLore(List.of(Component.translatable("item.bens-villagers.case_report.of", death.name())
                .withStyle(style -> style.withItalic(false).withColor(ChatFormatting.GRAY)))));
        return report;
    }

    /** One case: who, how, when and where, and where they are now, as seen from his cello. */
    private Component page(Death death, Component title, BlockPos cello) {
        MutableComponent page = Component.empty().append(title.copy().withStyle(ChatFormatting.BOLD));
        page.append("\n\n").append(death.name());
        deeds.deaths.trade(death).filter(trade -> !trade.getString().equals(death.name()))
                .ifPresent(trade -> page.append("\n").append(trade.copy().withStyle(ChatFormatting.DARK_GRAY)));
        page.append("\n\n").append(Deaths.cause(death));
        page.append("\n").append(Component.translatable("death.bens-villagers.day", death.day()));
        BlockPos scene = scene(death), now = new BlockPos(death.x(), death.y(), death.z());
        boolean drowned = death.cause() == Death.Cause.DROWNED;
        if (!death.lost()) {
            page.append("\n\n").append(Component.translatable(drowned ? "death.bens-villagers.went_in" : "report.bens-villagers.scene",
                    scene.getX(), scene.getY(), scene.getZ()));
        }
        if (drowned && death.state() == Death.State.REMAINS && death.found() && !scene.equals(now)) {
            page.append("\n").append(Component.translatable("report.bens-villagers.drifted", Math.round(Drift.away(scene, now))));
        }
        page.append("\n\n").append(Deaths.whereabouts(death).withStyle(death.open() ? ChatFormatting.DARK_RED : ChatFormatting.DARK_GRAY));
        BlockPos seek = death.lost() ? scene : now;
        if (death.open() && Drift.away(cello, seek) >= 1) {
            page.append("\n").append(Component.translatable("report.bens-villagers.away", Math.round(Drift.away(cello, seek)),
                    Component.translatable("report.bens-villagers.toward." + ServerMapGatherer.directionSuffix(
                            seek.getX() - cello.getX(), seek.getZ() - cello.getZ()).toLowerCase(java.util.Locale.ROOT))));
        }
        return page;
    }

    /** Keeps up with those who were turned, and with whoever has a keepsake, for his reports. */
    private void track(ServerLevel level) {
        for (Death death : store.get().allDeaths()) follow(level, death, MOVED);
    }

    /** Brings the place up to date if whoever it is about has gone this far, as long as that is loaded. */
    private Death follow(ServerLevel level, Death death, double moved) {
        boolean walks = death.state() == Death.State.ZOMBIE_VILLAGER || death.state() == Death.State.WITCH
                || death.state() == Death.State.CARRIED;
        Entity holder = walks && death.holder() != null ? level.getEntity(death.holder()) : null;
        if (holder == null || holder.blockPosition().closerThan(new BlockPos(death.x(), death.y(), death.z()), moved)) return death;
        Death now = death.with(death.state(), holder.getBlockX(), holder.getBlockY(), holder.getBlockZ());
        store.get().setDeath(now);
        return now;
    }

    // ---- His cello ----

    /** The cello a villager works at, or null if they are no inspector. */
    private static BlockPos celloOf(ServerLevel level, Villager villager) {
        if (!villager.getVillagerData().profession().is(ModVillagers.INSPECTOR)) return null;
        return villager.getBrain().getMemory(MemoryModuleType.JOB_SITE)
                .filter(site -> site.dimension() == level.dimension()).map(GlobalPos::pos).orElse(null);
    }
}
