package com.example.autotools;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;

import java.nio.file.Path;
import java.util.List;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public class AutoTools implements ClientModInitializer {
    static BlockPos pos1, pos2;

    static KeyBinding openKey;

    @Override
    public void onInitializeClient() {
        openKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.autotools.open",
                GLFW.GLFW_KEY_K,
                KeyBinding.Category.create(Identifier.of("autotools", "main"))));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (openKey.wasPressed()) {
                mc.setScreen(new AutoToolsScreen());
            }
            AutoMiner.tick(mc);
            AutoBuilder.tick(mc);
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> register(dispatcher));
    }

    static BlockPos min() {
        return new BlockPos(Math.min(pos1.getX(), pos2.getX()), Math.min(pos1.getY(), pos2.getY()), Math.min(pos1.getZ(), pos2.getZ()));
    }

    static BlockPos max() {
        return new BlockPos(Math.max(pos1.getX(), pos2.getX()), Math.max(pos1.getY(), pos2.getY()), Math.max(pos1.getZ(), pos2.getZ()));
    }

    /** The block you're looking at (optionally the empty space next to it), or your feet position. */
    static BlockPos pick(boolean offsetBySide) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.crosshairTarget instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            return offsetBySide ? hit.getBlockPos().offset(hit.getSide()) : hit.getBlockPos();
        }
        return mc.player.getBlockPos();
    }

    static String fmt(BlockPos p) {
        return p == null ? "unset" : p.getX() + " " + p.getY() + " " + p.getZ();
    }

    private static int say(CommandContext<FabricClientCommandSource> c, String msg) {
        c.getSource().sendFeedback(Text.literal(msg));
        return 1;
    }

    private static void register(CommandDispatcher<FabricClientCommandSource> d) {
        // ---------- /autotools (opens the menu) ----------
        d.register(literal("autotools").executes(c -> {
            MinecraftClient mc = MinecraftClient.getInstance();
            mc.send(() -> mc.setScreen(new AutoToolsScreen())); // next tick, so the chat screen doesn't close it
            return 1;
        }));

        // ---------- /automine ----------
        d.register(literal("automine")
                .then(literal("pos1").executes(c -> {
                    pos1 = pick(false);
                    return say(c, "[AutoMine] pos1 = " + fmt(pos1));
                }))
                .then(literal("pos2").executes(c -> {
                    pos2 = pick(false);
                    return say(c, "[AutoMine] pos2 = " + fmt(pos2));
                }))
                .then(literal("start").executes(c -> AutoMiner.start(c.getSource())))
                .then(literal("stop").executes(c -> {
                    AutoMiner.stop(MinecraftClient.getInstance(), "Stopped.");
                    return 1;
                }))
                .then(literal("walk").then(argument("on", BoolArgumentType.bool()).executes(c -> {
                    AutoMiner.walk = BoolArgumentType.getBool(c, "on");
                    return say(c, "[AutoMine] walk = " + AutoMiner.walk);
                })))
                .then(literal("status").executes(c -> say(c,
                        "[AutoMine] running=" + AutoMiner.running + " pos1=" + fmt(pos1) + " pos2=" + fmt(pos2) + " walk=" + AutoMiner.walk))));

        // ---------- /autobuild ----------
        d.register(literal("autobuild")
                .then(literal("list").executes(c -> {
                    List<String> names = Schematic.list();
                    if (names.isEmpty()) {
                        Path[] dirs = Schematic.folders();
                        return say(c, "[AutoBuild] No .schem files. Put them in " + dirs[0] + " or " + dirs[1]);
                    }
                    return say(c, "[AutoBuild] " + String.join(", ", names));
                }))
                .then(literal("load").then(argument("name", StringArgumentType.greedyString()).executes(c -> {
                    String name = StringArgumentType.getString(c, "name");
                    Path f = Schematic.find(name);
                    if (f == null) return say(c, "[AutoBuild] Not found: " + name + " (try /autobuild list)");
                    try {
                        AutoBuilder.schem = Schematic.load(f);
                        AutoBuilder.schemName = f.getFileName().toString();
                        Schematic s = AutoBuilder.schem;
                        return say(c, "[AutoBuild] Loaded " + AutoBuilder.schemName + " (" + s.width + "x" + s.height + "x" + s.length + "). Now /autobuild origin");
                    } catch (Exception ex) {
                        return say(c, "[AutoBuild] Failed to load: " + ex.getMessage());
                    }
                })))
                .then(literal("origin").executes(c -> {
                    AutoBuilder.origin = pick(true);
                    return say(c, "[AutoBuild] origin (min corner) = " + fmt(AutoBuilder.origin));
                }))
                .then(literal("rotate").then(argument("degrees", IntegerArgumentType.integer(0, 270)).executes(c -> {
                    int deg = IntegerArgumentType.getInteger(c, "degrees");
                    if (deg % 90 != 0) return say(c, "[AutoBuild] Use 0, 90, 180 or 270.");
                    AutoBuilder.rotation = deg;
                    return say(c, "[AutoBuild] rotation = " + deg);
                })))
                .then(literal("instant").then(argument("on", BoolArgumentType.bool()).executes(c -> {
                    AutoBuilder.instant = BoolArgumentType.getBool(c, "on");
                    return say(c, "[AutoBuild] instant (singleplayer only, exact block states) = " + AutoBuilder.instant);
                })))
                .then(literal("walk").then(argument("on", BoolArgumentType.bool()).executes(c -> {
                    AutoBuilder.walk = BoolArgumentType.getBool(c, "on");
                    return say(c, "[AutoBuild] walk = " + AutoBuilder.walk);
                })))
                .then(literal("clear").then(argument("on", BoolArgumentType.bool()).executes(c -> {
                    AutoBuilder.clear = BoolArgumentType.getBool(c, "on");
                    return say(c, "[AutoBuild] clear (replace blocks in the way) = " + AutoBuilder.clear);
                })))
                .then(literal("start").executes(c -> AutoBuilder.start(c.getSource())))
                .then(literal("stop").executes(c -> {
                    AutoBuilder.stop(MinecraftClient.getInstance(), "Stopped.");
                    return 1;
                }))
                .then(literal("status").executes(c -> say(c,
                        "[AutoBuild] running=" + AutoBuilder.running + " schem=" + AutoBuilder.schemName + " origin=" + fmt(AutoBuilder.origin)
                                + " rot=" + AutoBuilder.rotation + " instant=" + AutoBuilder.instant + " left=" + AutoBuilder.pendingCount()))));
    }
}
