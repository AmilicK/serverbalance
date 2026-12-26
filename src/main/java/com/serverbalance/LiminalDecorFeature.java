package com.serverbalance;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * 1.0.3: украшения лиминального измерения — белые столбы и лабиринты.
 *
 * Ставится через placed_feature (count + rarity_filter + in_square + heightmap).
 * Решением рандома: либо столб (высота pillar_min_height..pillar_max_height), либо
 * лабиринт из стен (maze_size клеток в сторону, 1 блок толщиной стены, высота 3),
 * выровненный по центру чанка (чтобы не ломать границы чанков).
 */
public record LiminalDecorFeature(float pillarChance, int pillarMinHeight, int pillarMaxHeight, int mazeSize)
        implements Feature {

    public static final MapCodec<LiminalDecorFeature> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Codec.FLOAT.optionalFieldOf("pillar_chance", 0.55F).forGetter(LiminalDecorFeature::pillarChance),
            Codec.INT.optionalFieldOf("pillar_min_height", 6).forGetter(LiminalDecorFeature::pillarMinHeight),
            Codec.INT.optionalFieldOf("pillar_max_height", 18).forGetter(LiminalDecorFeature::pillarMaxHeight),
            Codec.INT.optionalFieldOf("maze_size", 5).forGetter(LiminalDecorFeature::mazeSize)
    ).apply(instance, LiminalDecorFeature::new));

    @Override
    public MapCodec<? extends Feature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos pos) {
        BlockState wall = Blocks.CONCRETE.white().defaultBlockState();
        if (random.nextFloat() < pillarChance) {
            buildPillar(level, random, pos, wall);
        } else {
            buildMaze(level, random, pos, wall);
        }
        return true;
    }

    private void buildPillar(WorldGenLevel level, RandomSource random, BlockPos pos, BlockState wall) {
        int min = Math.max(2, pillarMinHeight);
        int max = Math.max(min, pillarMaxHeight);
        int height = min + random.nextInt(max - min + 1);
        int thickness = random.nextInt(4) == 0 ? 2 : 1; // каждый 4-й — толстый 2x2
        for (int dy = 0; dy < height; dy++) {
            for (int dx = 0; dx < thickness; dx++) {
                for (int dz = 0; dz < thickness; dz++) {
                    level.setBlock(pos.offset(dx, dy, dz), wall, 2);
                }
            }
        }
    }

    private void buildMaze(WorldGenLevel level, RandomSource random, BlockPos pos, BlockState wall) {
        int n = Math.max(2, Math.min(7, mazeSize));
        int g = 2 * n + 1; // размер сетки в блоках (стены+клетки)
        int ox = (pos.getX() >> 4) * 16 + Math.max(0, (16 - g) / 2);
        int oz = (pos.getZ() >> 4) * 16 + Math.max(0, (16 - g) / 2);
        int y = pos.getY();

        // true = стена, false = проход. Сначала всё стена, потом вырезаем проходы DFS-лабиринта.
        boolean[][] grid = new boolean[g][g];
        for (boolean[] row : grid) {
            Arrays.fill(row, true);
        }
        boolean[][] seen = new boolean[n][n];
        Deque<int[]> stack = new ArrayDeque<>();
        seen[0][0] = true;
        grid[1][1] = false;
        stack.push(new int[] { 0, 0 });
        int[][] dirs = { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } };
        while (!stack.isEmpty()) {
            int[] cur = stack.peek();
            List<int[]> options = new ArrayList<>();
            for (int[] d : dirs) {
                int nx = cur[0] + d[0];
                int nz = cur[1] + d[1];
                if (nx >= 0 && nx < n && nz >= 0 && nz < n && !seen[nx][nz]) {
                    options.add(new int[] { nx, nz, d[0], d[1] });
                }
            }
            if (options.isEmpty()) {
                stack.pop();
                continue;
            }
            int[] pick = options.get(random.nextInt(options.size()));
            int nx = pick[0];
            int nz = pick[1];
            seen[nx][nz] = true;
            grid[2 * nx + 1][2 * nz + 1] = false; // клетка
            grid[2 * cur[0] + 1 + pick[2]][2 * cur[1] + 1 + pick[3]] = false; // проход между клетками
            stack.push(new int[] { nx, nz });
        }

        for (int x = 0; x < g; x++) {
            for (int z = 0; z < g; z++) {
                if (!grid[x][z]) {
                    continue;
                }
                BlockPos base = new BlockPos(ox + x, y, oz + z);
                for (int dy = 0; dy < 3; dy++) {
                    level.setBlock(base.above(dy), wall, 2);
                }
            }
        }
    }
}