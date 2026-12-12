package dev.recall.mod.mixin;

import dev.recall.mod.DeathTrigger;
import dev.recall.mod.RecallClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatKillPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Two jobs. (1) Nothing typed into a card ever reaches the server: while a typed card is open, and
 * for a minute after, chat and commands holding that text are dropped. (2) Hear about deaths from
 * the server's own kill packet, so they're caught even when health never shows 0.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
    @Inject(method = "sendChat", at = @At("HEAD"), cancellable = true)
    private void recall$guardChat(String content, CallbackInfo ci) {
        if (!RecallClient.chatGuard().allows(content, System.currentTimeMillis())) ci.cancel();
    }

    @Inject(method = "sendCommand", at = @At("HEAD"), cancellable = true)
    private void recall$guardCommand(String command, CallbackInfo ci) {
        if (!RecallClient.chatGuard().allows(command, System.currentTimeMillis())) ci.cancel();
    }

    @Inject(method = "sendUnattendedCommand", at = @At("HEAD"), cancellable = true)
    private void recall$guardUnattended(String command, Screen screenAfterCommand, CallbackInfo ci) {
        if (!RecallClient.chatGuard().allows(command, System.currentTimeMillis())) ci.cancel();
    }

    @Inject(method = "handlePlayerCombatKill", at = @At("TAIL"))
    private void recall$onKilled(ClientboundPlayerCombatKillPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && packet.playerId() == mc.player.getId()) DeathTrigger.onDeath();
    }

    // Servers that fake deaths (minigames) usually say so in a title.
    @Inject(method = "setTitleText", at = @At("TAIL"))
    private void recall$onTitle(ClientboundSetTitleTextPacket packet, CallbackInfo ci) {
        DeathTrigger.onTitle(packet.text());
    }

    @Inject(method = "setSubtitleText", at = @At("TAIL"))
    private void recall$onSubtitle(ClientboundSetSubtitleTextPacket packet, CallbackInfo ci) {
        DeathTrigger.onTitle(packet.text());
    }
}
