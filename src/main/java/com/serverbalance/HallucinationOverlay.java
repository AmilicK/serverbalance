package com.serverbalance;

import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderHudEvent;

/**
 * Клиентский оверлей галлюцинаций (1.0.3): пульсирующая виньетка, глитч-полосы и
 * тёмные силуэты с глазами. Показывается, пока на игроке висит эффект
 * serverbalance:hallucination (сервер вешает его на время галлюцинации).
 *
 * Класс ссылается на клиентские типы, поэтому регистрируется только в ветке
 * FMLEnvironment.getDist() == Dist.CLIENT в ServerBalance.
 */
public class HallucinationOverlay {

    @SubscribeEvent
    public void onRenderHud(RenderHudEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !player.hasEffect(ServerBalance.HALLUCINATION)) {
            return;
        }
        GuiGraphicsExtractor g = event.getGuiGraphics();
        int w = mc.getWindow().getGuiScaledWidth();
        int h = mc.getWindow().getGuiScaledHeight();
        long time = player.level().getGameTime();
        Random rnd = new Random(time / 2L * 7919L + 13L); // меняется каждые 2 тика

        // 1. Пульсирующая виньетка по краям экрана.
        int pulse = 70 + (int) (50 * (0.5 + 0.5 * Math.sin(time * 0.12)));
        int dark = pulse << 24;
        int transparent = 0;
        int vw = Math.max(40, w / 6);
        int vh = Math.max(30, h / 5);
        g.fillGradient(0, 0, w, vh, dark, transparent);
        g.fillGradient(0, h - vh, w, h, transparent, dark);
        g.fillGradient(0, 0, vw, h, dark, transparent);
        g.fillGradient(w - vw, 0, w, h, transparent, dark);

        // 2. Глитч-полосы: случайные горизонтальные полосы.
        int bars = 2 + rnd.nextInt(3);
        for (int i = 0; i < bars; i++) {
            int y = rnd.nextInt(h);
            int bh = 1 + rnd.nextInt(3);
            int col = rnd.nextBoolean() ? 0x30FFFFFF : 0x55000000;
            g.fill(0, y, w, y + bh, col);
        }

        // 3. Тёмные силуэты с глазами (примерно раз в пару секунд с шансом).
        long bucket = time / 40L; // 2 секунды
        Random ghostRnd = new Random(bucket * 2654435761L);
        if (ghostRnd.nextFloat() < 0.45F) {
            int figH = (int) (h * (0.25F + ghostRnd.nextFloat() * 0.15F));
            int figW = Math.max(8, figH / 3);
            int fx = (int) (w * (0.1F + ghostRnd.nextFloat() * 0.8F));
            int feetY = (int) (h * 0.86F);
            int fy = feetY - figH;
            float t = (time % 40L) / 40.0F;
            int alpha = (int) (0xAA * Math.min(1.0F, Math.min(t * 4F, (1 - t) * 4F)));
            int col = alpha << 24;
            // голова
            g.fill(fx + figW / 4, fy, fx + figW * 3 / 4, fy + figH / 4, col);
            // тело
            g.fill(fx, fy + figH / 4, fx + figW, fy + figH, col);
            // глаза
            int eyeY = fy + figH / 8;
            int eyeCol = (Math.min(255, alpha + 60) << 24) | 0xE0D0FF;
            for (int side = 0; side < 2; side++) {
                int ex = fx + figW * (side == 0 ? 3 : 5) / 8;
                g.fill(ex, eyeY, ex + 2, eyeY + 2, eyeCol);
            }
        }

        // 4. Изредка — яркая вспышка-дисторшн на пару тиков.
        if (rnd.nextInt(60) == 0) {
            g.fill(0, 0, w, h, 0x22FFFFFF);
        }
    }
}