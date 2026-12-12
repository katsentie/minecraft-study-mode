package dev.recall.mod;

import dev.recall.core.Protocol;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.level.block.GrindstoneBlock;
import net.minecraft.world.level.block.LoomBlock;
import net.minecraft.world.level.block.StonecutterBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;

/**
 * Survival mode's other moments: before a villager trade or a workstation opens, a card comes up.
 * Once it closes (answered, missed or Esc), the trade or workstation opens as if you'd just clicked.
 * At most one of these every few minutes, so crafting doesn't turn into a quiz.
 */
public final class MomentTrigger {
    /** Fewest minutes between two of these cards. Deaths don't count. */
    static final long COOLDOWN_MS = 3 * 60_000;
    /** A held-back click older than this is dropped instead of done. */
    private static final long STALE_MS = 90_000;

    private static long lastCardAt = -COOLDOWN_MS;
    private static Runnable held;
    private static long heldAt;
    /** Set while a held-back click is being done again, so it isn't caught a second time. */
    private static boolean replaying;

    private MomentTrigger() {
    }

    /** From the useItemOn mixin: true holds the click back for a card. */
    public static boolean holdBlock(LocalPlayer player, InteractionHand hand, BlockHitResult hit) {
        if (!ready(player)) return false;
        Block block = player.level().getBlockState(hit.getBlockPos()).getBlock();
        if (!isWorkstation(block)) return false;
        return hold(() -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.gameMode != null && mc.player != null) mc.gameMode.useItemOn(mc.player, hand, hit);
        });
    }

    /** From the interact mixin: true holds the click back for a card. */
    public static boolean holdEntity(Player player, Entity entity, EntityHitResult hit, InteractionHand hand) {
        if (!(player instanceof LocalPlayer local) || !ready(local)) return false;
        if (!(entity instanceof AbstractVillager villager) || villager.isBaby()) return false;
        return hold(() -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.gameMode != null && mc.player != null && entity.isAlive()) mc.gameMode.interact(mc.player, entity, hit, hand);
        });
    }

    static boolean isWorkstation(Block b) {
        return b instanceof CraftingTableBlock || b instanceof AbstractFurnaceBlock || b instanceof AnvilBlock
                || b instanceof EnchantingTableBlock || b instanceof GrindstoneBlock || b instanceof StonecutterBlock
                || b instanceof LoomBlock || b instanceof BrewingStandBlock;
    }

    private static boolean ready(LocalPlayer player) {
        if (replaying || held != null) return false;
        Protocol.Settings set = RecallClient.link().settings();
        if (!set.enabled || !set.survival()) return false;
        // Sneak-clicking places blocks against a workstation instead of opening it.
        if (player.isSecondaryUseActive() || player.isDeadOrDying() || player.isSpectator()) return false;
        if (CardSession.active() || Minecraft.getInstance().gui.screen() != null) return false;
        return CardSession.now() - lastCardAt >= COOLDOWN_MS;
    }

    private static boolean hold(Runnable click) {
        Optional<Protocol.NextCard> next = RecallClient.link().take();
        if (next.isEmpty()) return false;
        Protocol.NextCard n = next.get();
        n.kind = "moment";
        held = click;
        heldAt = CardSession.now();
        lastCardAt = heldAt;
        CardSession.open(n);
        RecallClient.showCardScreen();
        return true;
    }

    /** From the client tick: once the card is gone, do the click that was held back. */
    static void tick(Minecraft mc) {
        if (held == null) return;
        if (mc.player == null || mc.player.isDeadOrDying() || CardSession.now() - heldAt > STALE_MS) {
            held = null;
            return;
        }
        if (CardSession.active() || mc.gui.screen() != null) return;
        Runnable click = held;
        held = null;
        replaying = true;
        try {
            click.run();
        } finally {
            replaying = false;
        }
    }
}
