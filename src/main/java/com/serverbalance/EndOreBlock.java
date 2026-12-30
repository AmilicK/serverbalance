package com.serverbalance;

import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Эндовая руда (тестовая текстура).
 * <p>
 * Правила:
 * <ul>
 *   <li>Спавнится только в Крае, по 1 штуке на чанк, только рядом со стеблем хоруса.</li>
 *   <li>Хорус может расти на ней (как на эндер-камне).</li>
 *   <li>Добывается только незеритовой киркой.</li>
 *   <li>Выпадает сама себя ровно 1 штуку — удача не даёт дополнительных кристаллов.</li>
 * </ul>
 */
public class EndOreBlock extends Block {

    public EndOreBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                          Player player, net.minecraft.world.InteractionHand hand,
                                          BlockHitResult hitResult) {
        return InteractionResult.PASS;
    }
}
