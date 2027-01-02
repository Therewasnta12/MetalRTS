package dev.metalrt;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/** The photosensitivity warning: one card over Minecraft's usual screen background. */
final class WarningScreen extends Screen {
    private static final String TEXT = "MetalRTS may have bugs that cause flashing or flickering, which could "
            + "make photosensitive people feel uncomfortable.\n\nUse it at your own risk.";
    private static final int PAD = 20, LINE = 12;
    private final Screen back;
    private List<FormattedCharSequence> lines;
    private int left, top, right, bottom;

    WarningScreen(Screen back) {
        super(Component.literal("Photosensitivity warning"));
        this.back = back;
    }

    @Override
    protected void init() {
        int w = Math.min(280, width - 16);
        lines = font.split(Component.literal(TEXT), w - 2 * PAD);
        int h = lines.size() * LINE + 86;
        left = (width - w) / 2;
        top = (height - h) / 2;
        right = left + w;
        bottom = top + h;
        addRenderableWidget(Button.builder(Component.literal("I understand"), b -> minecraft.gui.setScreen(back))
                .bounds(width / 2 - 60, bottom - PAD - 20, 120, 20).build());
    }

    @Override
    public Component getNarrationMessage() {
        return Component.literal(title.getString() + ". " + TEXT);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.fill(left, top, right, bottom, 0xFF181B24);
        g.fill(left, top, right, top + 2, 0xFFFFB84D);
        g.centeredText(font, title, width / 2, top + PAD, 0xFFFFFFFF);
        for (int i = 0; i < lines.size(); i++) {
            g.centeredText(font, lines.get(i), width / 2, top + PAD + 22 + i * LINE, 0xFFB8BFCC);
        }
        super.extractRenderState(g, mouseX, mouseY, partialTick); // the button, over the card
    }
}
