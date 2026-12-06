package com.example.autotools;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.Vec3d;

/** Tiny helpers for aiming and straight-line walking. This is NOT a pathfinder. */
final class Walker {
    private Walker() {}

    static void lookAt(ClientPlayerEntity p, Vec3d target) {
        Vec3d d = target.subtract(p.getEyePos());
        double h = Math.sqrt(d.x * d.x + d.z * d.z);
        p.setYaw((float) (Math.toDegrees(Math.atan2(d.z, d.x)) - 90.0));
        p.setPitch((float) -Math.toDegrees(Math.atan2(d.y, h)));
    }

    static void towards(MinecraftClient mc, Vec3d target) {
        ClientPlayerEntity p = mc.player;
        if (p == null) return;
        double dx = target.x - p.getX();
        double dz = target.z - p.getZ();
        if (dx * dx + dz * dz < 0.5 * 0.5) {
            release(mc);
            return;
        }
        p.setYaw((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0));
        mc.options.forwardKey.setPressed(true);
        mc.options.jumpKey.setPressed(p.horizontalCollision);
    }

    static void release(MinecraftClient mc) {
        mc.options.forwardKey.setPressed(false);
        mc.options.jumpKey.setPressed(false);
    }
}
