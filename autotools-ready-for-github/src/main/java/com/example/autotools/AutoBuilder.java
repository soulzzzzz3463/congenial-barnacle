package com.example.autotools;

import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.FluidBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;

/** Places a loaded schematic bottom-to-top, either by real block placement or instantly (singleplayer only). */
final class AutoBuilder {
    private AutoBuilder() {}

    record Entry(BlockPos pos, BlockState state) {}

    static Schematic schem;
    static String schemName = "";
    static BlockPos origin;
    static int rotation = 0; // 0, 90, 180, 270
    static boolean running;
    static boolean instant;
    static boolean walk = true;
    static boolean clear; // mine/overwrite non-replaceable blocks that are in the way
    static int delay = 0; // ticks to wait between actions (helps with server anti-cheat / rate limits)
    private static int cooldown;

    private static LinkedList<Entry> pending = new LinkedList<>();
    private static int idle;

    static int pendingCount() {
        return pending.size();
    }

    static void rebuild() {
        pending = new LinkedList<>();
        if (schem == null || origin == null) return;
        BlockRotation rot = switch (rotation) {
            case 90 -> BlockRotation.CLOCKWISE_90;
            case 180 -> BlockRotation.CLOCKWISE_180;
            case 270 -> BlockRotation.COUNTERCLOCKWISE_90;
            default -> BlockRotation.NONE;
        };
        int w = schem.width, h = schem.height, l = schem.length;
        List<Entry> list = new ArrayList<>();
        for (int y = 0; y < h; y++) {
            for (int z = 0; z < l; z++) {
                for (int x = 0; x < w; x++) {
                    BlockState s = schem.get(x, y, z);
                    if (s.isAir() || s.isOf(Blocks.STRUCTURE_VOID)) continue;
                    int rx, rz;
                    switch (rotation) {
                        case 90 -> { rx = l - 1 - z; rz = x; }
                        case 180 -> { rx = w - 1 - x; rz = l - 1 - z; }
                        case 270 -> { rx = z; rz = w - 1 - x; }
                        default -> { rx = x; rz = z; }
                    }
                    list.add(new Entry(origin.add(rx, y, rz), s.rotate(rot)));
                }
            }
        }
        list.sort(Comparator.comparingInt((Entry e) -> e.pos().getY())); // stable: keeps z/x order within a layer
        pending.addAll(list);
    }

    static int start(FabricClientCommandSource src) {
        String m = begin();
        src.sendFeedback(Text.literal("[AutoBuild] " + m));
        return running ? 1 : 0;
    }

    static String begin() {
        if (schem == null) return "Load a schematic first.";
        if (origin == null) return "Set the origin first.";
        rebuild();
        idle = 0;
        cooldown = 0;
        running = true;
        return "Building " + schemName + " (" + pending.size() + " blocks). Instant: " + instant;
    }

    static String load(String name) {
        java.nio.file.Path f = Schematic.find(name);
        if (f == null) return "Not found: " + name;
        try {
            schem = Schematic.load(f);
            schemName = f.getFileName().toString();
            return "Loaded " + schemName + " (" + schem.width + "x" + schem.height + "x" + schem.length + ")";
        } catch (Exception ex) {
            return "Failed to load: " + ex.getMessage();
        }
    }

    static void stop(MinecraftClient mc, String why) {
        running = false;
        Walker.release(mc);
        if (mc.player != null) mc.player.sendMessage(Text.literal("[AutoBuild] " + why), false);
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
        if (pending.isEmpty()) {
            stop(mc, "Build complete.");
            return;
        }

        ServerWorld serverWorld = null;
        if (instant) {
            if (mc.getServer() != null) serverWorld = mc.getServer().getWorld(w.getRegistryKey());
            if (serverWorld == null) {
                stop(mc, "Instant mode only works in singleplayer.");
                return;
            }
        }

        if (!instant && cooldown > 0) {
            cooldown--;
            return;
        }

        Vec3d eye = p.getEyePos();
        double reach = p.getBlockInteractionRange() - 0.4;
        double r2 = reach * reach;
        int budget = instant ? 300 : 1;
        int scanned = 0;
        boolean acted = false;
        BlockPos firstOutOfReach = null;
        Set<Block> missing = new LinkedHashSet<>();

        Iterator<Entry> it = pending.iterator();
        while (it.hasNext() && scanned++ < 3000 && budget > 0) {
            Entry e = it.next();
            BlockState cur = w.getBlockState(e.pos());
            if (cur.getBlock() == e.state().getBlock()) {
                it.remove();
                continue;
            }
            boolean free = cur.isAir() || cur.isReplaceable();
            if (!free && !clear) {
                it.remove(); // something else is already there; leave it alone
                continue;
            }

            if (instant) {
                final BlockPos fp = e.pos();
                final BlockState fs = e.state();
                final ServerWorld sw = serverWorld;
                mc.getServer().execute(() -> sw.setBlockState(fp, fs, Block.NOTIFY_ALL));
                it.remove();
                budget--;
                acted = true;
                continue;
            }

            if (eye.squaredDistanceTo(Vec3d.ofCenter(e.pos())) > r2) {
                if (firstOutOfReach == null) firstOutOfReach = e.pos();
                continue;
            }

            if (!free) { // clear mode: break the block in the way first
                Vec3d c = Vec3d.ofCenter(e.pos());
                Walker.lookAt(p, c);
                AutoMiner.selectTool(p, cur);
                Direction face = Direction.getFacing(eye.x - c.x, eye.y - c.y, eye.z - c.z);
                mc.interactionManager.updateBlockBreakingProgress(e.pos(), face);
                p.swingHand(Hand.MAIN_HAND);
                budget--;
                acted = true;
                continue;
            }

            Direction support = findSupport(w, e.pos());
            if (support == null) continue; // nothing to click against yet, maybe later

            if (!selectItem(mc, p, e.state())) {
                missing.add(e.state().getBlock());
                continue;
            }

            BlockPos n = e.pos().offset(support);
            Direction clickedFace = support.getOpposite();
            Vec3d hitPos = Vec3d.ofCenter(n).add(Vec3d.of(clickedFace.getVector()).multiply(0.5));
            Walker.lookAt(p, hitPos);
            BlockHitResult hit = new BlockHitResult(hitPos, clickedFace, n, false);
            ActionResult r = mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, hit);
            if (r.isAccepted()) p.swingHand(Hand.MAIN_HAND);
            budget--;
            acted = true;
        }

        if (acted) {
            idle = 0;
            Walker.release(mc);
            if (!instant) cooldown = delay;
            return;
        }

        idle++;
        if (walk && firstOutOfReach != null) {
            Walker.towards(mc, Vec3d.ofCenter(firstOutOfReach));
            if (idle < 300) return;
        }
        if (idle > 200) {
            StringBuilder sb = new StringBuilder("Stopped with " + pending.size() + " blocks left");
            if (!missing.isEmpty()) {
                sb.append(". Missing in hotbar: ");
                int k = 0;
                for (Block b : missing) {
                    if (k++ > 0) sb.append(", ");
                    sb.append(b.getName().getString());
                    if (k >= 6) { sb.append("..."); break; }
                }
            } else {
                sb.append(" (unreachable or nothing to place against).");
            }
            stop(mc, sb.toString());
        }
    }

    private static Direction findSupport(ClientWorld w, BlockPos pos) {
        Direction[] order = {Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP};
        for (Direction d : order) {
            BlockState s = w.getBlockState(pos.offset(d));
            if (!s.isAir() && !s.isReplaceable() && !(s.getBlock() instanceof FluidBlock)) return d;
        }
        return null;
    }

    private static boolean selectItem(MinecraftClient mc, ClientPlayerEntity p, BlockState state) {
        Item item = state.getBlock().asItem();
        if (item == Items.AIR) return false;
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < 9; i++) {
            if (inv.getStack(i).isOf(item)) {
                inv.setSelectedSlot(i);
                return true;
            }
        }
        if (p.isCreative()) {
            mc.interactionManager.clickCreativeStack(new ItemStack(item, 64), 36 + inv.getSelectedSlot());
            return true;
        }
        return false;
    }
}
