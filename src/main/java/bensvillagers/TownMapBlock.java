package bensvillagers;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The Town Map block — right-clicking it (like a crafting table) opens the town map
 * overlay on the client and returns {@link InteractionResult#SUCCESS} so the held item
 * is never placed on this block.
 *
 * <p>The server opens a {@link TownMapMenu} for the block's slots and sends {@link OpenMapPayload} to the player, which
 * anchors the window to this block's village. This works in singleplayer AND on a
 * dedicated server. This class references NO client-only GUI classes (MapScreen is only
 * touched through the packet handler in {@link BensVillagersMod}), so it loads safely
 * on a dedicated server.
 */
public class TownMapBlock extends Block {
    /** A small table: the top with the map on it, four legs, and the spyglass's mount at the back. */
    public static final VoxelShape SHAPE = net.minecraft.world.phys.shapes.Shapes.or(
            Block.box(0.5, 10, 0.5, 15.5, 12, 15.5),
            Block.box(1, 0, 1, 3, 10, 3), Block.box(13, 0, 1, 15, 10, 3),
            Block.box(1, 0, 13, 3, 10, 15), Block.box(13, 0, 13, 15, 10, 15),
            Block.box(7, 12, 3, 9, 16, 14));

    public TownMapBlock() {
        // Wood-like block: wood sounds, planks-like hardness/toughness. Mined fastest
        // with an axe (see data/minecraft/tags/block/mineable/axe.json). Drops itself
        // via its loot table, so it can be picked up and moved.
        super(V.woodSound(BlockBehaviour.Properties.of())
                .strength(2.0f, 3.0f)
                .noOcclusion()
                .setId(ResourceKey.create(Registries.BLOCK, ModBlocks.TOWN_MAP_ID)));
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hitResult) {
        return openMap(level, player, pos);
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level,
                                          BlockPos pos, Player player, InteractionHand hand,
                                          BlockHitResult hitResult) {
        // Returning SUCCESS consumes the interaction so the held item is never placed.
        return openMap(level, player, pos);
    }

    /**
     * On the logical server, ask the player's client to open the map overlay and consume
     * the interaction (SUCCESS) so nothing is placed. On the logical client we simply
     * return SUCCESS (the server sends the payload).
     */
    private InteractionResult openMap(Level level, Player player, BlockPos pos) {
        if (!level.isClientSide() && player instanceof ServerPlayer sp) {
            // Compat: pre-handshake (old) clients cannot decode the current
            // OpenMapPayload — leave them in vanilla instead of disconnecting.
            if (!BensVillagersServer.clientCompatible(sp.getUUID())) {
                Log.event("[compat] town-map click from pre-handshake client "
                        + sp.getName().getString() + " — not sending map payload");
                return InteractionResult.SUCCESS;
            }
            sp.openMenu(new SimpleMenuProvider((id, inventory, p) ->
                    new TownMapMenu(id, inventory, ContainerLevelAccess.create(level, pos)), getName()));
            // Anchor the map to THIS block: the current village is the one
            // containing/nearest the block, pinned for the whole map session.
            ServerPlayNetworking.send(sp, new OpenMapPayload(pos.getX(), pos.getY(), pos.getZ()));
            // Always-on audit line so the server log shows exactly when (and how often)
            // the town-map block was clicked — compare with the client's
            // "OpenMapPayload received" line to trace the open flow end to end.
            Log.event("[mapflow] server: town-map block right-click by "
                    + sp.getName().getString() + " at " + sp.blockPosition()
                    + " -> OpenMapPayload sent");
        }
        return InteractionResult.SUCCESS;
    }

    /** Or villagers try to walk through it, between the legs, and are stuck there. */
    @Override
    protected boolean isPathfindable(BlockState state, net.minecraft.world.level.pathfinder.PathComputationType type) {
        return false;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos,
                                  CollisionContext context) {
        return SHAPE;
    }
}
