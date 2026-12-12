package dev.recall.mod.mixin;

import dev.recall.mod.MomentTrigger;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Survival mode: opening a workstation or trading with a villager can bring a card first. The
 * click is held back (nothing is sent to the server) and done again once the card closes.
 */
@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {
    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
    private void recall$useItemOn(LocalPlayer player, InteractionHand hand, BlockHitResult hit,
                                  CallbackInfoReturnable<InteractionResult> cir) {
        if (MomentTrigger.holdBlock(player, hand, hit)) cir.setReturnValue(InteractionResult.CONSUME);
    }

    @Inject(method = "interact", at = @At("HEAD"), cancellable = true)
    private void recall$interact(Player player, Entity entity, EntityHitResult hit, InteractionHand hand,
                                 CallbackInfoReturnable<InteractionResult> cir) {
        if (MomentTrigger.holdEntity(player, entity, hit, hand)) cir.setReturnValue(InteractionResult.CONSUME);
    }
}
