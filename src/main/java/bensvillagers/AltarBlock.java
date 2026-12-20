package bensvillagers;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * The witch doctor's workstation. A keepsake, a totem of undying and, for a tainted keepsake, a
 * golden apple are laid on it like books in a chiseled bookshelf; once a witch doctor works here
 * the ritual begins, and at dawn the villager walks out.
 */
public class AltarBlock extends Block implements EntityBlock {
    public static final BooleanProperty KEEPSAKE = BooleanProperty.create("keepsake");
    public static final BooleanProperty TOTEM = BooleanProperty.create("totem");
    public static final BooleanProperty APPLE = BooleanProperty.create("apple");

    public AltarBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(KEEPSAKE, false).setValue(TOTEM, false).setValue(APPLE, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(KEEPSAKE, TOTEM, APPLE);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new AltarBlockEntity(pos, state);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide() || type != ModBlocks.ALTAR_ENTITY) return null;
        return (BlockEntityTicker<T>) (BlockEntityTicker<AltarBlockEntity>) (l, pos, s, altar) -> {
            if (l instanceof ServerLevel server && server.getGameTime() % 20 == 0) VillagerHooks.altarTick(server, pos, altar);
        };
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
            InteractionHand hand, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof AltarBlockEntity altar) || !AltarBlockEntity.belongsOnAltar(stack) || !altar.wants(stack)) {
            return InteractionResult.TRY_WITH_EMPTY_HAND;
        }
        if (level instanceof ServerLevel server && !VillagerHooks.offerOnAltar(server, pos, altar, player, stack)) {
            return InteractionResult.FAIL;
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof AltarBlockEntity altar) || altar.isEmpty()) return InteractionResult.PASS;
        if (level instanceof ServerLevel server) VillagerHooks.takeFromAltar(server, pos, altar, player);
        return InteractionResult.SUCCESS;
    }
}
