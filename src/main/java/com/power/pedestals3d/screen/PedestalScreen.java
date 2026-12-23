package com.power.pedestals3d.screen;

import com.power.pedestals3d.network.ModNetwork;
import com.power.pedestals3d.network.UpdatePedestalPacket;
import com.power.pedestals3d.util.ModelDataJson;
import com.power.pedestals3d.util.ObjectLoader;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * Pedestal configuration screen (Minecraft 1.20.1).
 * All positions below are relative to the panel's top-left corner.
 */
public class PedestalScreen extends Screen implements MenuAccess<PedestalMenu> {

    private static final ResourceLocation WIDGETS = new ResourceLocation("textures/gui/widgets.png");
    private static final String KEY = "gui.pedestals3d.pedestal.";

    private static final int GUI_WIDTH  = 220;
    private static final int GUI_HEIGHT = 175;

    // Object list (made shorter so the "Selected" line fits above Save)
    private static final int LIST_X = 9,   LIST_Y = 27, LIST_W = 180;
    private static final int ROW_H  = 12,  ROWS   = 6,  LIST_H = ROW_H * ROWS;   // 27..99

    // Scroll bar beside the list
    private static final int BAR_X  = 194, BAR_W  = 14;
    private static final int THUMB_W = 12, THUMB_H = 15;

    private static final int LABEL_TEXT_Y = 102;
    private static final int FIELD_Y      = 112;
    private static final int SELECTED_Y   = 137;
    private static final int SAVE_Y       = 149;

    private static final int TEXT_DARK = 0x404040;

    private final PedestalMenu menu;

    private EditBox      labelField;
    private Button       toggleButton;
    private List<String> objectNames;
    private int          selectedIndex = -1;
    private int          scrollOffset  = 0;
    private boolean      showLabel     = false;
    private boolean      draggingThumb = false;

    private int left, top;

    public PedestalScreen(PedestalMenu menu, Inventory inv, Component title) {
        super(title);
        this.menu = menu;
    }

    @Override
    public PedestalMenu getMenu() { return menu; }

    // ─────────────────────────────────────────────────────────────────
    // Init
    // ─────────────────────────────────────────────────────────────────

    @Override
    protected void init() {
        super.init();
        left = (width  - GUI_WIDTH)  / 2;
        top  = (height - GUI_HEIGHT) / 2;

        String currentObject = "";
        String currentLabel  = "";
        if (menu.getBlockEntity() != null) {
            currentObject = menu.getBlockEntity().getSelectedObject();
            currentLabel  = menu.getBlockEntity().getLabelText();
            showLabel     = menu.getBlockEntity().isShowLabel();
        }

        objectNames   = ObjectLoader.discoverObjects();
        selectedIndex = objectNames.indexOf(currentObject);
        if (selectedIndex >= ROWS) scrollOffset = Math.min(selectedIndex - ROWS / 2, maxScroll());

        // ON / OFF: show the label above the model
        toggleButton = addRenderableWidget(Button.builder(toggleText(), b -> {
                    showLabel = !showLabel;
                    b.setMessage(toggleText());
                })
                .bounds(left + 8, top + FIELD_Y, 30, 20)
                .tooltip(Tooltip.create(Component.translatable(KEY + "show_label")))
                .build());

        labelField = new EditBox(font, left + 40, top + FIELD_Y, 170, 20,
                Component.translatable(KEY + "label"));
        labelField.setMaxLength(ModelDataJson.MAX_LABEL_LENGTH);
        labelField.setValue(currentLabel);
        labelField.setHint(Component.literal("{'text':'name','color':'gold'}"));
        addRenderableWidget(labelField);

        addRenderableWidget(Button.builder(Component.translatable(KEY + "save"), b -> saveAndClose())
                .bounds(left + 60, top + SAVE_Y, 100, 20)
                .build());
    }

    /** Name label from an object's model_data.json, or "" if it has none. */
    private String defaultLabel(int idx) {
        if (idx < 0 || idx >= objectNames.size()) return "";
        ModelDataJson data = ObjectLoader.loadModelData(objectNames.get(idx));
        return data == null ? "" : data.labelJson;
    }

    /**
     * Picking an object fills in its "name" from model_data.json and turns the label on,
     * unless you typed your own label (anything other than the previous object's name).
     */
    private void selectObject(int idx) {
        String current = labelField.getValue();
        boolean untouched = current.isBlank() || current.equals(defaultLabel(selectedIndex));
        selectedIndex = idx;
        if (!untouched) return;

        String label = defaultLabel(idx);
        labelField.setValue(label);
        labelField.moveCursorToStart();
        if (!label.isEmpty() && !showLabel) {
            showLabel = true;
            toggleButton.setMessage(toggleText());
        }
    }

    private Component toggleText() {
        return Component.translatable(KEY + (showLabel ? "on" : "off"));
    }

    // ─────────────────────────────────────────────────────────────────
    // Rendering
    // ─────────────────────────────────────────────────────────────────

    @Override
    public void render(GuiGraphics gfx, int mouseX, int mouseY, float partialTick) {
        renderBackground(gfx);                       // 1.20.1: dims the world behind
        drawPanel(gfx, left, top, GUI_WIDTH, GUI_HEIGHT);

        int lx = left + LIST_X, ly = top + LIST_Y;
        int bx = left + BAR_X;

        // list and scroll-bar wells, same darkening as the design
        gfx.fill(lx, ly, lx + LIST_W, ly + LIST_H, 0x80000000);
        gfx.fill(bx, ly, bx + BAR_W,  ly + LIST_H, 0x80000000);

        // rows
        Component hoveredFull = null;
        if (objectNames.isEmpty()) {
            gfx.drawString(font, Component.translatable(KEY + "no_objects"), lx + 3, ly + 3, 0xAAAAAA, false);
        }
        for (int i = 0; i < ROWS; i++) {
            int idx = i + scrollOffset;
            if (idx >= objectNames.size()) break;
            int ry = ly + i * ROW_H;
            boolean hovered = mouseX >= lx && mouseX < lx + LIST_W && mouseY >= ry && mouseY < ry + ROW_H;
            if (idx == selectedIndex)  gfx.fill(lx, ry, lx + LIST_W, ry + ROW_H, 0x60FFFFFF);
            else if (hovered)          gfx.fill(lx, ry, lx + LIST_W, ry + ROW_H, 0x25FFFFFF);

            String name = objectNames.get(idx);
            String shown = font.plainSubstrByWidth(name, LIST_W - 6);
            if (!shown.equals(name)) {
                shown = font.plainSubstrByWidth(name, LIST_W - 6 - font.width("...")) + "...";
                if (hovered) hoveredFull = Component.literal(name);
            }
            gfx.drawString(font, shown, lx + 3, ry + 2, idx == selectedIndex ? 0xFFFF55 : 0xFFFFFF, true);
        }

        drawThumb(gfx, mouseX, mouseY);

        // labels
        Component title = Component.translatable(KEY + "title");
        gfx.drawString(font, title, left + (GUI_WIDTH - font.width(title)) / 2, top + 6, TEXT_DARK, false);
        gfx.drawString(font, Component.translatable(KEY + "object"), left + 10, top + 17, TEXT_DARK, false);
        gfx.drawString(font, Component.translatable(KEY + "label"),  left + 9,  top + LABEL_TEXT_Y, TEXT_DARK, false);

        Component sel = (selectedIndex >= 0 && selectedIndex < objectNames.size())
                ? Component.literal(objectNames.get(selectedIndex))
                : Component.translatable(KEY + "none");
        String selText = Component.translatable(KEY + "selected", sel).getString();
        gfx.drawString(font, font.plainSubstrByWidth(selText, GUI_WIDTH - 18),
                left + 9, top + SELECTED_Y, TEXT_DARK, false);

        super.render(gfx, mouseX, mouseY, partialTick);   // buttons and the text box

        if (hoveredFull != null) gfx.renderTooltip(font, hoveredFull, mouseX, mouseY);
    }

    /** Vanilla-style grey panel with a black outline and bevelled edges. */
    private static void drawPanel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x + 1, y,         x + w - 1, y + h,     0xFF000000);
        g.fill(x,     y + 1,     x + w,     y + h - 1, 0xFF000000);
        g.fill(x + 1, y + 1,     x + w - 1, y + h - 1, 0xFFFFFFFF);   // highlight
        g.fill(x + 2, y + 2,     x + w - 1, y + h - 1, 0xFF555555);   // shadow
        g.fill(x + 2, y + 2,     x + w - 2, y + h - 2, 0xFFC6C6C6);   // face
    }

    private void drawThumb(GuiGraphics gfx, int mouseX, int mouseY) {
        int tx = left + BAR_X + 1, ty = thumbY();
        boolean active  = maxScroll() > 0;
        boolean hovered = active && (draggingThumb
                || (mouseX >= tx && mouseX < tx + THUMB_W && mouseY >= ty && mouseY < ty + THUMB_H));
        int v = 46 + (active ? (hovered ? 2 : 1) : 0) * 20;          // disabled / normal / hovered
        gfx.blitNineSliced(WIDGETS, tx, ty, THUMB_W, THUMB_H, 3, 3, 200, 20, 0, v);
    }

    // ─────────────────────────────────────────────────────────────────
    // Scrolling
    // ─────────────────────────────────────────────────────────────────

    private int maxScroll() { return Math.max(0, objectNames.size() - ROWS); }

    private int thumbY() {
        int travel = LIST_H - 2 - THUMB_H;
        int max = maxScroll();
        return top + LIST_Y + 1 + (max == 0 ? 0 : Math.round(travel * scrollOffset / (float) max));
    }

    private void scrollToMouse(double mouseY) {
        int travel = LIST_H - 2 - THUMB_H;
        double pos = (mouseY - (top + LIST_Y + 1) - THUMB_H / 2.0) / travel;
        scrollOffset = Mth.clamp((int) Math.round(pos * maxScroll()), 0, maxScroll());
    }

    private boolean overList(double mx, double my) {
        return mx >= left + LIST_X && mx < left + LIST_X + LIST_W && my >= top + LIST_Y && my < top + LIST_Y + LIST_H;
    }

    private boolean overBar(double mx, double my) {
        return mx >= left + BAR_X && mx < left + BAR_X + BAR_W && my >= top + LIST_Y && my < top + LIST_Y + LIST_H;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {   // 1.20.1 signature
        if (overList(mouseX, mouseY) || overBar(mouseX, mouseY)) {
            scrollOffset = Mth.clamp(scrollOffset - (int) Math.signum(delta), 0, maxScroll());
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && overBar(mouseX, mouseY) && maxScroll() > 0) {
            draggingThumb = true;
            scrollToMouse(mouseY);
            labelField.setFocused(false);
            return true;
        }
        if (button == 0 && overList(mouseX, mouseY)) {
            int idx = (int) (mouseY - (top + LIST_Y)) / ROW_H + scrollOffset;
            if (idx < objectNames.size() && idx != selectedIndex) selectObject(idx);
            labelField.setFocused(false);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (draggingThumb) { scrollToMouse(mouseY); return true; }
        return super.mouseDragged(mouseX, mouseY, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0) draggingThumb = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    // ─────────────────────────────────────────────────────────────────
    // Keys
    // ─────────────────────────────────────────────────────────────────

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (labelField.isFocused()) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) { labelField.setFocused(false); return true; }
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) { saveAndClose(); return true; }
            labelField.keyPressed(keyCode, scanCode, modifiers);
            return true;   // don't let E / numbers etc. leak to the game while typing
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) { onClose(); return true; }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (labelField.isFocused()) return labelField.charTyped(codePoint, modifiers);
        return super.charTyped(codePoint, modifiers);
    }

    // ─────────────────────────────────────────────────────────────────
    // Misc
    // ─────────────────────────────────────────────────────────────────

    @Override public boolean isPauseScreen() { return false; }

    private void saveAndClose() {
        String chosen = (selectedIndex >= 0 && selectedIndex < objectNames.size())
                ? objectNames.get(selectedIndex) : "";
        ModNetwork.CHANNEL.sendToServer(new UpdatePedestalPacket(
                menu.getPos(), chosen, labelField.getValue(), showLabel));
        onClose();
    }
}
