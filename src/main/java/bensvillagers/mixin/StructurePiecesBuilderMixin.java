package bensvillagers.mixin;

import java.util.List;

import bensvillagers.RegistrarOffices;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A village is planned in full before any of it is built: the moment to keep it to one office. */
@Mixin(value = StructurePiecesBuilder.class, remap = false)
abstract class StructurePiecesBuilderMixin {
    @Shadow(remap = false)
    @Final
    private List<StructurePiece> pieces;

    @Inject(method = "build", at = @At("HEAD"), remap = false)
    private void bensvillagers$oneOffice(CallbackInfoReturnable<PiecesContainer> result) {
        RegistrarOffices.keepOne(pieces);
    }
}
