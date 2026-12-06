package com.example.autotools;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.util.List;

/** Menu opened with the K key or /autotools. */
public class AutoToolsScreen extends Screen {
    private static final int[] DELAYS = {0, 1, 2, 4, 8};

    private List<String> schematics = List.of();
    private int schemIndex;
    private String status = "";

    private ButtonWidget schemBtn, rotBtn, mineWalkBtn, buildWalkBtn, instantBtn, clearBtn, delayBtn;

    public AutoToolsScreen() {
        super(Text.literal("AutoTools"));
    }

    private ButtonWidget add(int x, int y, int w, String label, ButtonWidget.PressAction action) {
        return addDrawableChild(ButtonWidget.builder(Text.literal(label), action).dimensions(x, y, w, 20).build());
    }

    @Override
    protected void init() {
        schematics = Schematic.list();
        int found = schematics.indexOf(AutoBuilder.schemName);
        if (found >= 0) schemIndex = found;
        if (schemIndex >= schematics.size()) schemIndex = 0;

        MinecraftClient mc = MinecraftClient.getInstance();
        int cx = width / 2;
        int lx = cx - 155, rx = cx + 5, bw = 150, hw = 73;

        // ---------------- Auto Mine (left column) ----------------
        add(lx, 46, bw, "Set Pos1 (block you looked at)", b -> {
            AutoTools.pos1 = AutoTools.pick(false);
            status = "pos1 = " + AutoTools.fmt(AutoTools.pos1);
        });
        add(lx, 70, bw, "Set Pos2 (block you looked at)", b -> {
            AutoTools.pos2 = AutoTools.pick(false);
            status = "pos2 = " + AutoTools.fmt(AutoTools.pos2);
        });
        add(lx, 94, hw, "Pos1 = my feet", b -> {
            AutoTools.pos1 = mc.player.getBlockPos();
            status = "pos1 = " + AutoTools.fmt(AutoTools.pos1);
        });
        add(lx + hw + 4, 94, hw, "Pos2 = my feet", b -> {
            AutoTools.pos2 = mc.player.getBlockPos();
            status = "pos2 = " + AutoTools.fmt(AutoTools.pos2);
        });
        mineWalkBtn = add(lx, 118, bw, "", b -> {
            AutoMiner.walk = !AutoMiner.walk;
            refresh();
        });
        add(lx, 142, hw, "Start Mining", b -> {
            status = AutoMiner.begin();
            if (AutoMiner.running) close();
        });
        add(lx + hw + 4, 142, hw, "Stop", b -> {
            AutoMiner.stop(mc, "Stopped.");
            status = "Mining stopped.";
        });

        // ---------------- Auto Build (right column) ----------------
        schemBtn = add(rx, 46, bw, "", b -> {
            if (schematics.isEmpty()) {
                status = "No .schem files found (see folders below).";
                return;
            }
            schemIndex = (schemIndex + 1) % schematics.size();
            refresh();
        });
        add(rx, 70, bw, "Load selected schematic", b -> {
            if (schematics.isEmpty()) {
                status = "No .schem files found.";
                return;
            }
            status = AutoBuilder.load(schematics.get(schemIndex));
            refresh();
        });
        add(rx, 94, hw, "Origin (looked at)", b -> {
            AutoBuilder.origin = AutoTools.pick(true);
            status = "origin = " + AutoTools.fmt(AutoBuilder.origin);
        });
        add(rx + hw + 4, 94, hw, "Origin = my feet", b -> {
            AutoBuilder.origin = mc.player.getBlockPos();
            status = "origin = " + AutoTools.fmt(AutoBuilder.origin);
        });
        rotBtn = add(rx, 118, hw, "", b -> {
            AutoBuilder.rotation = (AutoBuilder.rotation + 90) % 360;
            refresh();
        });
        buildWalkBtn = add(rx + hw + 4, 118, hw, "", b -> {
            AutoBuilder.walk = !AutoBuilder.walk;
            refresh();
        });
        instantBtn = add(rx, 142, hw, "", b -> {
            if (!AutoBuilder.instant && !mc.isInSingleplayer()) {
                status = "Instant mode only works in singleplayer.";
                return;
            }
            AutoBuilder.instant = !AutoBuilder.instant;
            refresh();
        });
        clearBtn = add(rx + hw + 4, 142, hw, "", b -> {
            AutoBuilder.clear = !AutoBuilder.clear;
            refresh();
        });
        delayBtn = add(rx, 166, bw, "", b -> {
            int i = 0;
            for (int k = 0; k < DELAYS.length; k++) if (DELAYS[k] == AutoBuilder.delay) i = k;
            AutoBuilder.delay = DELAYS[(i + 1) % DELAYS.length];
            refresh();
        });
        add(rx, 190, hw, "Start Build", b -> {
            status = AutoBuilder.begin();
            if (AutoBuilder.running) close();
        });
        add(rx + hw + 4, 190, hw, "Stop", b -> {
            AutoBuilder.stop(mc, "Stopped.");
            status = "Build stopped.";
        });

        add(cx - 50, height - 26, 100, "Close", b -> close());
        refresh();
    }

    private static String onOff(boolean v) {
        return v ? "ON" : "OFF";
    }

    private void refresh() {
        mineWalkBtn.setMessage(Text.literal("Walk to blocks: " + onOff(AutoMiner.walk)));
        String name = schematics.isEmpty() ? "(none found)" : schematics.get(schemIndex);
        schemBtn.setMessage(Text.literal("Schematic: " + name));
        rotBtn.setMessage(Text.literal("Rotate: " + AutoBuilder.rotation));
        buildWalkBtn.setMessage(Text.literal("Walk: " + onOff(AutoBuilder.walk)));
        instantBtn.setMessage(Text.literal("Instant: " + onOff(AutoBuilder.instant)));
        clearBtn.setMessage(Text.literal("Clear: " + onOff(AutoBuilder.clear)));
        delayBtn.setMessage(Text.literal("Delay between blocks: " + AutoBuilder.delay + " tick(s)"));
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        int cx = width / 2, lx = cx - 155;

        ctx.drawCenteredTextWithShadow(textRenderer, Text.literal("AutoTools"), cx, 12, 0xFFFFFFFF);
        ctx.drawCenteredTextWithShadow(textRenderer, Text.literal("Auto Mine"), cx - 80, 32, 0xFFFFD866);
        ctx.drawCenteredTextWithShadow(textRenderer, Text.literal("Auto Build"), cx + 80, 32, 0xFFFFD866);

        int y = 170;
        int gray = 0xFFAAAAAA;
        ctx.drawTextWithShadow(textRenderer, Text.literal("Pos1: " + AutoTools.fmt(AutoTools.pos1)), lx, y, gray);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Pos2: " + AutoTools.fmt(AutoTools.pos2)), lx, y + 11, gray);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Origin: " + AutoTools.fmt(AutoBuilder.origin)), lx, y + 22, gray);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Loaded: " + (AutoBuilder.schemName.isEmpty() ? "-" : AutoBuilder.schemName)), lx, y + 33, gray);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Mining: " + (AutoMiner.running ? "running" : "idle")
                + "  Build: " + (AutoBuilder.running ? AutoBuilder.pendingCount() + " left" : "idle")), lx, y + 44, gray);

        if (!status.isEmpty()) {
            ctx.drawCenteredTextWithShadow(textRenderer, Text.literal(status), cx, height - 42, 0xFF88FF88);
        }
        if (schematics.isEmpty()) {
            ctx.drawCenteredTextWithShadow(textRenderer, Text.literal("Put .schem files in .minecraft/schematics"), cx + 80, 216, 0xFFFF8888);
        }
    }

    @Override
    public boolean shouldPause() {
        return false; // keep the game running (important on servers / for walking)
    }
}
