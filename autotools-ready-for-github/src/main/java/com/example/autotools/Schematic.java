package com.example.autotools;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtSizeTracker;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Property;
import net.minecraft.util.Identifier;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Reads Sponge schematics (.schem v2 and v3, as saved by WorldEdit / FAWE). */
final class Schematic {
    final int width, height, length;
    private final BlockState[] blocks;

    private Schematic(int w, int h, int l, BlockState[] blocks) {
        this.width = w;
        this.height = h;
        this.length = l;
        this.blocks = blocks;
    }

    BlockState get(int x, int y, int z) {
        return blocks[x + z * width + y * width * length];
    }

    static Path[] folders() {
        Path game = FabricLoader.getInstance().getGameDir();
        return new Path[]{game.resolve("schematics"), game.resolve("config").resolve("worldedit").resolve("schematics")};
    }

    static Path find(String name) {
        for (Path dir : folders()) {
            for (String cand : new String[]{name, name + ".schem"}) {
                Path p = dir.resolve(cand);
                if (Files.isRegularFile(p)) return p;
            }
        }
        return null;
    }

    static List<String> list() {
        List<String> out = new ArrayList<>();
        for (Path dir : folders()) {
            if (!Files.isDirectory(dir)) continue;
            try (Stream<Path> s = Files.list(dir)) {
                s.map(x -> x.getFileName().toString()).filter(n -> n.endsWith(".schem")).forEach(out::add);
            } catch (IOException ignored) {
            }
        }
        return out;
    }

    static Schematic load(Path file) throws IOException {
        NbtCompound root = NbtIo.readCompressed(file, NbtSizeTracker.ofUnlimitedBytes());
        NbtCompound s = root.getCompound("Schematic").orElse(root); // v3 wraps everything in "Schematic"

        int w = s.getShort("Width", (short) 0) & 0xFFFF;
        int h = s.getShort("Height", (short) 0) & 0xFFFF;
        int l = s.getShort("Length", (short) 0) & 0xFFFF;
        if (w == 0 || h == 0 || l == 0) throw new IOException("Not a Sponge .schem file (no dimensions)");

        NbtCompound palette;
        byte[] data;
        if (s.contains("Blocks")) { // v3
            NbtCompound b = s.getCompound("Blocks").orElseThrow(() -> new IOException("Missing Blocks"));
            palette = b.getCompound("Palette").orElseThrow(() -> new IOException("Missing Palette"));
            data = b.getByteArray("Data").orElseThrow(() -> new IOException("Missing Data"));
        } else { // v2
            palette = s.getCompound("Palette").orElseThrow(() -> new IOException("Missing Palette"));
            data = s.getByteArray("BlockData").orElseThrow(() -> new IOException("Missing BlockData"));
        }

        Map<Integer, BlockState> byId = new HashMap<>();
        for (String key : palette.getKeys()) {
            byId.put(palette.getInt(key, 0), parseState(key));
        }

        BlockState air = Blocks.AIR.getDefaultState();
        BlockState[] arr = new BlockState[w * h * l];
        int i = 0;
        for (int idx = 0; idx < arr.length; idx++) {
            int value = 0, shift = 0;
            while (i < data.length) {
                int b = data[i++];
                value |= (b & 0x7F) << shift;
                if ((b & 0x80) == 0) break;
                shift += 7;
            }
            arr[idx] = byId.getOrDefault(value, air);
        }
        return new Schematic(w, h, l, arr);
    }

    static BlockState parseState(String s) {
        int br = s.indexOf('[');
        String name = br < 0 ? s : s.substring(0, br);
        Identifier id = Identifier.tryParse(name);
        Block block = (id != null && Registries.BLOCK.containsId(id)) ? Registries.BLOCK.get(id) : Blocks.AIR;
        BlockState st = block.getDefaultState();
        if (br >= 0 && s.endsWith("]")) {
            for (String kv : s.substring(br + 1, s.length() - 1).split(",")) {
                int eq = kv.indexOf('=');
                if (eq < 0) continue;
                Property<?> prop = block.getStateManager().getProperty(kv.substring(0, eq));
                if (prop != null) st = setProp(st, prop, kv.substring(eq + 1));
            }
        }
        return st;
    }

    private static <T extends Comparable<T>> BlockState setProp(BlockState s, Property<T> p, String v) {
        return p.parse(v).map(val -> s.with(p, val)).orElse(s);
    }
}
