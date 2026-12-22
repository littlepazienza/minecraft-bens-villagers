package bensvillagers.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Adds the trades of a villager's level to what they offer. */
@Mixin(value = Villager.class, remap = false)
public interface VillagerAccess {
    @Invoker(value = "updateTrades", remap = false)
    void bensvillagers$updateTrades(ServerLevel level);
}
