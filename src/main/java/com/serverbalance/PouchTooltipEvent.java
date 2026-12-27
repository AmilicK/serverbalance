package com.serverbalance;

import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import com.mojang.serialization.DataResult;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * Client-side tooltip for the potion pouch: hovering over it shows how many potions
 * are stored inside and lists the first few.
 */
public class PouchTooltipEvent {

    @SubscribeEvent
    public void onTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (!AlchemyEvents.isPouch(stack)) {
            return;
        }

        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        ListTag contents;
        if (cd == null || !cd.contains("serverbalance:contents")) {
            contents = new ListTag();
        } else {
            contents = cd.copyTag().getListOrEmpty("serverbalance:contents");
        }

        List<Component> tooltip = event.getToolTip();
        if (contents.isEmpty()) {
            tooltip.add(Component.translatable("bal.pouch.empty").withStyle(ChatFormatting.GRAY));
        } else {
            tooltip.add(Component.translatable("bal.pouch.tooltip", contents.size())
                    .withStyle(ChatFormatting.AQUA));
            var registryAccess = Minecraft.getInstance().level != null
                    ? Minecraft.getInstance().level.registryAccess()
                    : null;
            int shown = 0;
            for (int i = 0; i < contents.size() && shown < 6; i++) {
                CompoundTag entry = contents.getCompoundOrEmpty(i);
                ItemStack potion = registryAccess != null
                        ? tagToStack(registryAccess, entry)
                        : ItemStack.EMPTY;
                if (!potion.isEmpty()) {
                    tooltip.add(Component.literal("  \u00b7 " + potion.getDisplayName().getString())
                            .withStyle(ChatFormatting.GRAY));
                    shown++;
                }
            }
            if (contents.size() > shown) {
                tooltip.add(Component.literal("  ...").withStyle(ChatFormatting.DARK_GRAY));
            }
        }
    }

    private static ItemStack tagToStack(RegistryAccess registryAccess,
                                        CompoundTag tag) {
        DataResult<ItemStack> parsed = ItemStack.CODEC.parse(NbtOps.INSTANCE, tag);
        Optional<ItemStack> opt = parsed.result();
        return opt.isPresent() ? opt.get() : ItemStack.EMPTY;
    }
}
