package io.github.operagtx.hearthholm.world.capital;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;

/**
 * SPN2: the royal capital as drawn by {@code tools/gen_capital.py} - a 224x72x224 voxel box
 * (palette + run-length encoded columns), its design surface per column and the marks file
 * (spawn, arena, NPC posts, banners, plinths, race gates...). Local x,z run -112..111, y = 0 is the ground.
 */
public final class CapitalData {
    public final int w, h, d, yBottom, margin;
    public final BlockState[] palette;
    /** palette indices, column by column: index = ((x * d) + z) * h + (y - yBottom). */
    public final short[] voxels;
    /** design surface y per column, x-major. */
    public final short[] surf;
    public final JsonObject marks;

    private CapitalData(int w, int h, int d, int yBottom, int margin, BlockState[] palette, short[] voxels, short[] surf, JsonObject marks) {
        this.w = w; this.h = h; this.d = d; this.yBottom = yBottom; this.margin = margin;
        this.palette = palette; this.voxels = voxels; this.surf = surf; this.marks = marks;
    }

    public int half() { return w / 2; }

    /** palette index at local (x, y, z); 0 (air) outside the box. */
    public int at(int x, int y, int z) {
        int ix = x + w / 2, iz = z + d / 2, iy = y - yBottom;
        if (ix < 0 || ix >= w || iz < 0 || iz >= d || iy < 0 || iy >= h) return 0;
        return voxels[(ix * d + iz) * h + iy];
    }

    public int surface(int x, int z) {
        return surf[(x + w / 2) * d + (z + d / 2)];
    }

    /** Distance of a column from the outer edge of the box: 0 on the edge. */
    public int edgeDist(int x, int z) {
        int ix = x + w / 2, iz = z + d / 2;
        return Math.min(Math.min(ix, w - 1 - ix), Math.min(iz, d - 1 - iz));
    }

    public static JsonObject loadMarks() throws IOException {
        try (InputStream in = open("capital_marks.json")) {
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    public static CapitalData load(HolderLookup<Block> blocks) throws IOException {
        JsonObject marks = loadMarks();
        try (DataInputStream in = new DataInputStream(new GZIPInputStream(open("capital.bin"), 1 << 16))) {
            byte[] magic = new byte[6];
            in.readFully(magic);
            if (!"HHCAP1".equals(new String(magic, StandardCharsets.US_ASCII))) throw new IOException("bad capital header");
            int w = in.readInt(), h = in.readInt(), d = in.readInt(), below = in.readInt();
            int n = in.readInt(), margin = in.readInt();
            BlockState[] palette = new BlockState[n];
            for (int i = 0; i < n; i++) {
                byte[] b = new byte[in.readUnsignedShort()];
                in.readFully(b);
                String s = new String(b, StandardCharsets.UTF_8);
                BlockState state;
                try {
                    state = BlockStateParser.parseForBlock(blocks, s, false).blockState();
                } catch (Exception e) {
                    io.github.operagtx.hearthholm.Hearthholm.LOG.warn("capital: unknown state {} ({})", s, e.getMessage());
                    state = Blocks.AIR.defaultBlockState();
                }
                palette[i] = state;
            }
            short[] vox = new short[w * h * d];
            int runs = in.readInt(), p = 0;
            for (int r = 0; r < runs; r++) {
                int len = varint(in), idx = varint(in);
                java.util.Arrays.fill(vox, p, p + len, (short) idx);
                p += len;
            }
            if (p != vox.length) throw new IOException("capital voxels " + p + " != " + vox.length);
            short[] surf = new short[w * d];
            for (int i = 0; i < surf.length; i++) surf[i] = in.readShort();
            return new CapitalData(w, h, d, -below, margin, palette, vox, surf, marks);
        }
    }

    private static InputStream open(String name) throws IOException {
        InputStream in = CapitalData.class.getResourceAsStream("/data/hearthholm/capital/" + name);
        if (in == null) throw new IOException("missing capital resource " + name);
        return in;
    }

    private static int varint(DataInputStream in) throws IOException {
        int v = 0, shift = 0, b;
        do {
            b = in.readUnsignedByte();
            v |= (b & 0x7F) << shift;
            shift += 7;
        } while ((b & 0x80) != 0);
        return v;
    }
}
