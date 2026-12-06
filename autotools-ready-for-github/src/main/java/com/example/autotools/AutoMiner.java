package com.example.autotools;

import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.block.BlockState;
import net.minecraft.block.FluidBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.HashSet;
import java.util.Set;

/** Mines every block inside the selected region, top layer first. */
final class AutoMiner {
    private AutoMiner() {}

    static boolean running;
    static boolean walk = true;

    private static final Set<BlockPos> skipped = new HashSet<>();
    private static BlockPos current;
    private static int currentTicks;
    private static BlockPos far;
    private static int farTicks;
    private static int scanCooldown;
    private static boolean warned;

    static int start(FabricClientCommandSource src) {
        String m = begin();
        src.sendFeedback(Text.literal("[AutoMine] " + m));
        return running ? 1 : 0;
    }

    static String begin() {
        if (AutoTools.pos1 == null || AutoTools.pos2 == null) {
            return "Set pos1 and pos2 first.";
        }
        skipped.clear();
        current = null;
        far = null;
        farTicks = 0;
        scanCooldown = 0;
        warned = false;
        running = true;
        BlockPos min = AutoTools.min(), max = AutoTools.max();
        long vol = (long) (max.getX() - min.getX() + 1) * (max.getY() - min.getY() + 1) * (max.getZ() - min.getZ() + 1);
        return "Started on " + vol + " blocks. Walk: " + walk;
    }

    static void stop(MinecraftClient mc, String why) {
        running = false;
        Walker.release(mc);
        if (mc.player != null) mc.player.sendMessage(Text.literal("[AutoMine] " + why), false);
    }

    static void tick(MinecraftClient mc) {
        if (!running) return;
        ClientPlayerEntity p = mc.player;
        ClientWorld w = mc.world;
        if (p == null || w == null || mc.interactionManager == null) {
            running = false;
            return;
        }
        if (mc.currentScreen != null) return;

        BlockPos target = pickInReach(p, w);
        if (target != null) {
            Walker.release(mc);
            mine(mc, p, w, target);
            return;
        }
        current = null;

        if (--scanCooldown <= 0) {
            scanCooldown = 20;
            BlockPos f = findFar(w, p.getEyePos());
            if (f != null && f.equals(far)) {
                farTicks += 20;
                if (farTicks > 400) { // can't get to it, give up on that block
                    skipped.add(f);
                    f = null;
                    farTicks = 0;
                }
            } else {
                farTicks = 0;
            }
            far = f;
        }
        if (far == null) {
            stop(mc, "Done - nothing left to mine in the region.");
            return;
        }
        if (walk) {
            Walker.towards(mc, Vec3d.ofCenter(far));
        } else if (!warned) {
            warned = true;
            p.sendMessage(Text.literal("[AutoMine] Blocks remain out of reach. Move closer or use /automine walk true"), false);
        }
    }

    private static void mine(MinecraftClient mc, ClientPlayerEntity p, ClientWorld w, BlockPos pos) {
        if (!pos.equals(current)) {
            current = pos;
            currentTicks = 0;
        }
        if (++currentTicks > 200) {
            skipped.add(pos);
            current = null;
            return;
        }
        Vec3d c = Vec3d.ofCenter(pos);
        Walker.lookAt(p, c);
        selectTool(p, w.getBlockState(pos));
        Vec3d eye = p.getEyePos();
        Direction face = Direction.getFacing(eye.x - c.x, eye.y - c.y, eye.z - c.z);
        mc.interactionManager.updateBlockBreakingProgress(pos, face);
        p.swingHand(Hand.MAIN_HAND);
    }

    static void selectTool(ClientPlayerEntity p, BlockState state) {
        PlayerInventory inv = p.getInventory();
        int best = inv.getSelectedSlot();
        float bestSpeed = inv.getStack(best).getMiningSpeedMultiplier(state);
        for (int i = 0; i < 9; i++) {
            float s = inv.getStack(i).getMiningSpeedMultiplier(state);
            if (s > bestSpeed + 0.01f) {
                bestSpeed = s;
                best = i;
            }
        }
        inv.setSelectedSlot(best);
    }

    static boolean minable(ClientWorld w, BlockPos pos) {
        BlockState s = w.getBlockState(pos);
        return !s.isAir() && !(s.getBlock() instanceof FluidBlock) && s.getHardness(w, pos) >= 0;
    }

    private static BlockPos pickInReach(ClientPlayerEntity p, ClientWorld w) {
        double reach = p.getBlockInteractionRange() - 0.4;
        double r2 = reach * reach;
        Vec3d eye = p.getEyePos();
        int r = (int) Math.ceil(reach);
        BlockPos min = AutoTools.min(), max = AutoTools.max();
        int x0 = Math.max(min.getX(), (int) Math.floor(eye.x) - r), x1 = Math.min(max.getX(), (int) Math.floor(eye.x) + r);
        int y0 = Math.max(min.getY(), (int) Math.floor(eye.y) - r), y1 = Math.min(max.getY(), (int) Math.floor(eye.y) + r);
        int z0 = Math.max(min.getZ(), (int) Math.floor(eye.z) - r), z1 = Math.min(max.getZ(), (int) Math.floor(eye.z) + r);

        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (int y = y1; y >= y0; y--) {
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (skipped.contains(pos) || !minable(w, pos)) continue;
                    double d = eye.squaredDistanceTo(Vec3d.ofCenter(pos));
                    if (d > r2) continue;
                    double score = -y * 1000.0 + d; // highest layer first, then nearest
                    if (score < bestScore) {
                        bestScore = score;
                        best = pos;
                    }
                }
            }
        }
        return best;
    }

    private static BlockPos findFar(ClientWorld w, Vec3d from) {
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.iterate(AutoTools.min(), AutoTools.max())) {
            if (skipped.contains(pos) || !minable(w, pos)) continue;
            double score = -pos.getY() * 1000.0 + from.squaredDistanceTo(Vec3d.ofCenter(pos));
            if (score < bestScore) {
                bestScore = score;
                best = pos.toImmutable();
            }
        }
        return best;
    }
}
