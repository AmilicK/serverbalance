package com.serverbalance;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Эндовая руда: спавнится только в Крае, 1 штука на чанк, только рядом со стеблем хоруса.
 * Проверка измерения не требуется — фича добавляется только в биомы Края через биом-модификатор.
 */
public class EndOreFeature implements Feature {

    public static final MapCodec<EndOreFeature> CODEC = MapCodec.unit(new EndOreFeature());

    @Override
    public MapCodec<? extends EndOreFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos pos) {
        // pos — это начало чанка (chunkX << 4, 0, chunkZ << 4)
        int chunkX = pos.getX();
        int chunkZ = pos.getZ();

        // Уже сгенерировали в этом чанке? (простая проверка по случайным позициям)
        // Пробуем до 16 случайных позиций на поверхности чанка
        for (int i = 0; i < 16; i++) {
            int x = chunkX + random.nextInt(16);
            int z = chunkZ + random.nextInt(16);
            int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);

            BlockPos surface = new BlockPos(x, y, z);
            BlockPos below = surface.below();

            BlockState surfaceState = level.getBlockState(surface);
            BlockState belowState = level.getBlockState(below);

            // Ищем эндер-камень под воздухом, рядом с хорусом
            if (!surfaceState.isAir()) {
                continue;
            }
            if (!belowState.is(Blocks.END_STONE)) {
                continue;
            }

            // Ищем chorus в радиусе 2 блоков от поверхности
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    BlockPos chorusPos = new BlockPos(x + dx, y, z + dz);
                    BlockState chorusState = level.getBlockState(chorusPos);
                    if (chorusState.is(Blocks.CHORUS_FLOWER) || chorusState.is(Blocks.CHORUS_PLANT)) {
                        // Заменяем эндер-камень под воздухом на руду
                        level.setBlock(below, ServerBalance.END_ORE.get().defaultBlockState(), 2);
                        return true;
                    }
                }
            }
        }

        return false;
    }
}
