package dev.fakebase;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;

/** Einblendung in Glas-Optik beim Ein- und Ausschalten. */
final class Glass {
    private static String title;
    private static long start, readyAt;

    static void register() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("fake_base", "glass"),
                (graphics, delta) -> render(graphics));
    }

    static void show(String text) {
        title = text;
        start = System.currentTimeMillis();
        readyAt = 0;
    }

    private static void render(GuiGraphics g) {
        if (title == null) return;
        Minecraft mc = Minecraft.getInstance();
        long now = System.currentTimeMillis();
        float progress = FakeBase.buildProgress();
        if (progress >= 1 && readyAt == 0) readyAt = Math.max(now, start + 900);
        float in = Math.min(1, (now - start) / 350f);
        float out = readyAt == 0 ? 1 : 1 - Math.max(0, now - readyAt - 900) / 450f;
        if (out <= 0) { title = null; return; }
        float alpha = in * Math.min(1, out);
        if (alpha < 0.05f) return;

        int w = 210, h = 64;
        int x = (g.guiWidth() - w) / 2;
        float ease = 1 - (1 - in) * (1 - in) * (1 - in);
        int y = (int) (-h + (h + 18) * ease); // gleitet von oben herein

        g.nextStratum();
        if (mc.screen == null) {
            try {
                g.blurBeforeThisStratum(); // Weichzeichnen, nur einmal pro Bild möglich
            } catch (IllegalStateException ignored) {
                // ein anderes HUD hat schon weichgezeichnet
            }
        }
        rounded(g, x - 2, y + 2, w + 4, h + 3, 18, color(0x30000000, alpha));  // Schatten
        rounded(g, x, y, w, h, 16, color(0x80FFFFFF, alpha));                  // heller Rand
        rounded(g, x + 1, y + 1, w - 2, h - 2, 15, color(0x90303440, alpha));  // getöntes Glas
        rounded(g, x + 3, y + 2, w - 6, h / 2 - 4, 13, color(0x1CFFFFFF, alpha)); // Glanz oben

        g.drawCenteredString(mc.font, title, x + w / 2, y + 12, color(0xFFFFFFFF, alpha));
        g.drawCenteredString(mc.font, "MADE BY WW CLAUDE WW", x + w / 2, y + 27, color(0xB0FFFFFF, alpha));
        rounded(g, x + 24, y + 46, w - 48, 6, 3, color(0x40FFFFFF, alpha));
        int filled = (int) ((w - 48) * Math.min(progress, Math.min(1, (now - start) / 900f)));
        if (filled >= 6) rounded(g, x + 24, y + 46, filled, 6, 3, color(0xF0FFFFFF, alpha));
    }

    private static int color(int argb, float alpha) {
        return (int) ((argb >>> 24) * alpha) << 24 | argb & 0xFFFFFF;
    }

    private static void rounded(GuiGraphics g, int x, int y, int w, int h, int r, int color) {
        for (int row = 0; row < h; row++) {
            int edge = Math.min(row, h - 1 - row);
            int inset = 0;
            if (edge < r) {
                double dy = r - edge - 0.5;
                inset = (int) Math.round(r - Math.sqrt(Math.max(0, r * r - dy * dy)));
            }
            g.fill(x + inset, y + row, x + w - inset, y + row + 1, color);
        }
    }
}
