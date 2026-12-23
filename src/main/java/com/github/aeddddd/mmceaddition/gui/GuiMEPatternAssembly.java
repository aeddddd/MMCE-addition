package com.github.aeddddd.mmceaddition.gui;

import com.github.aeddddd.mmceaddition.network.PacketHandler;
import com.github.aeddddd.mmceaddition.network.PktMEPatternAssemblyReturn;
import com.github.aeddddd.mmceaddition.network.PktMEPatternAssemblyScroll;
import com.github.aeddddd.mmceaddition.network.PktMEPatternAssemblySelect;
import com.github.aeddddd.mmceaddition.tile.TileMEPatternAssembly;
import net.minecraft.client.gui.GuiButton;
import org.lwjgl.input.Mouse;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.io.IOException;
import java.util.List;

/** 固定像素的 1.12 风格面板。底部留出按钮的普通、悬停两帧。 */
@SideOnly(Side.CLIENT)
public class GuiMEPatternAssembly extends GuiContainer {

    private static final ResourceLocation TEXTURE = new ResourceLocation(
            "mmceaddition", "textures/gui/me_pattern_assembly.png");

    private static final int GUI_WIDTH = 256;
    private static final int GUI_HEIGHT = 240;
    private static final int BORDER_HEIGHT = 3;
    private static final int COLOR_TEXT = 0x404040;
    private static final int COLOR_SELECTED = 0x7066CCFF;

    private GuiButton previousPage, nextPage;
    private int requestedPage = -1;

    private static final int BUFFER_START = ContainerMEPatternAssembly.PATTERNS + ContainerMEPatternAssembly.CATALYST_SLOTS;
    private static final int BUFFER_END = ContainerMEPatternAssembly.PLAYER_START;

    /** 缓冲面板右上角"物品/流体"视图切换按钮的区域（相对 GUI 左上角）。 */
    private static final int MODE_BTN_X = 226;
    private static final int MODE_BTN_Y = 9;
    private static final int MODE_BTN_W = 25;
    private static final int MODE_BTN_H = 11;

    /** "返还全部输入到 ME 网络"按钮的区域（相对 GUI 左上角，样板槽上方的空白条带）。 */
    private static final int RETURN_BTN_X = 109;
    private static final int RETURN_BTN_Y = 8;
    private static final int RETURN_BTN_W = 61;
    private static final int RETURN_BTN_H = 14;

    private final TileMEPatternAssembly assembly;
    private final ContainerMEPatternAssembly container;

    /** 缓冲面板视图模式：false=物品缓冲，true=流体缓冲（纯客户端状态）。 */
    private boolean fluidMode = false;

    /** "返还全部输入到 ME 网络"按钮（服务端权威执行，见 PktMEPatternAssemblyReturn）。 */
    private GuiButton returnButton;

    public GuiMEPatternAssembly(TileMEPatternAssembly assembly, ContainerMEPatternAssembly container) {
        super(container);
        this.assembly = assembly;
        this.container = container;
        this.xSize = GUI_WIDTH;
        this.ySize = GUI_HEIGHT;
    }

    @Override
    public void initGui() {
        super.initGui();
        returnButton = new GuiButton(0, guiLeft + RETURN_BTN_X, guiTop + RETURN_BTN_Y,
                RETURN_BTN_W, RETURN_BTN_H, I18n.format("gui.mepatternassembly.return"));
        buttonList.add(returnButton);
        buttonList.add(previousPage = new GuiButton(1, guiLeft + 95, guiTop + 100, 15, 12, "<"));
        buttonList.add(nextPage = new GuiButton(2, guiLeft + 154, guiTop + 100, 15, 12, ">"));
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button == previousPage) changePage(-1);
        if (button == nextPage) changePage(1);
        if (button == returnButton) {
            PacketHandler.INSTANCE.sendToServer(new PktMEPatternAssemblyReturn(assembly.getPos(), container.windowId));
        }
    }

    private void changePage(int direction) {
        int page = container.pageStart() / TileMEPatternAssembly.PAGE_SIZE + direction;
        if (requestedPage >= 0 || page < 0 || page >= TileMEPatternAssembly.PAGES
                || !mc.player.inventory.getItemStack().isEmpty()) return;
        requestedPage = page;
        PacketHandler.INSTANCE.sendToServer(new PktMEPatternAssemblySelect(
                page * TileMEPatternAssembly.PAGE_SIZE, assembly.getPos(), container.windowId));
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        mc.getTextureManager().bindTexture(TEXTURE);
        drawTexturedModalRect(guiLeft, guiTop, 0, 0, GUI_WIDTH, GUI_HEIGHT);
        if (fluidMode) drawFluidBuffers();
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        fontRenderer.drawString(fontRenderer.trimStringToWidth(I18n.format("gui.mepatternassembly.title"), 99), 7, 11, COLOR_TEXT);
        fontRenderer.drawString(fontRenderer.trimStringToWidth(I18n.format("gui.mepatternassembly.input"), 43), 183, 10, COLOR_TEXT);
        fontRenderer.drawString(fontRenderer.trimStringToWidth(I18n.format("gui.mepatternassembly.output"), 70), 183, 119, COLOR_TEXT);
        fontRenderer.drawString(I18n.format("gui.mepatternassembly.inventory"), 8, 103, COLOR_TEXT);
        fontRenderer.drawString(I18n.format("gui.mepatternassembly.catalyst"), 8, 190, COLOR_TEXT);

        // 高亮当前选中的样板槽
        int selected = container.getSelectedSlot();
        int selX = 8 + (selected % 9) * 18;
        int selY = 28 + ((selected - container.pageStart()) / 9) * 18;
        String pages = (selected / TileMEPatternAssembly.PAGE_SIZE + 1) + "/" + TileMEPatternAssembly.PAGES;
        fontRenderer.drawString(pages, 132 - fontRenderer.getStringWidth(pages) / 2, 102, COLOR_TEXT);
        drawRect(selX, selY, selX + 16, selY + 16, COLOR_SELECTED);

        // 缓冲面板"物品/流体"视图切换按钮
        String modeText = I18n.format(fluidMode
                ? "gui.mepatternassembly.mode.fluid" : "gui.mepatternassembly.mode.item");
        boolean hovered = mouseX >= guiLeft + MODE_BTN_X && mouseX < guiLeft + MODE_BTN_X + MODE_BTN_W
                && mouseY >= guiTop + MODE_BTN_Y && mouseY < guiTop + MODE_BTN_Y + MODE_BTN_H;
        GlStateManager.color(1, 1, 1, 1);
        mc.getTextureManager().bindTexture(TEXTURE);
        drawTexturedModalRect(MODE_BTN_X - 1, MODE_BTN_Y - 1, hovered ? 28 : 0, 241, 27, 13);
        modeText = fontRenderer.trimStringToWidth(modeText, MODE_BTN_W);
        fontRenderer.drawString(modeText,
                MODE_BTN_X + (MODE_BTN_W - fontRenderer.getStringWidth(modeText)) / 2,
                MODE_BTN_Y + 2, hovered ? 0xFFFFFFA0 : 0xFFFFFFFF);
        com.github.aeddddd.mmceaddition.network.PktPatternStatus st = container.status;
        String state = st == null ? "..." : I18n.format("gui.mepatternassembly." +
                (!st.hasPattern ? "empty" : st.running ? "running" : st.failures > 0 ? "failed" : st.blocked ? "pending"
                        : st.stocked ? "ready" : "waiting"));
        fontRenderer.drawStringWithShadow("#" + (selected + 1), 123, 203, 0xFFFFFF);
        fontRenderer.drawStringWithShadow(fontRenderer.trimStringToWidth(state, 43), 123, 214,
                st != null && st.failures > 0 ? 0xFFBBBB : 0xFFFFFF);
        fontRenderer.drawStringWithShadow(st == null ? "-" : fontRenderer.trimStringToWidth("x" + st.parallel, 43),
                123, 225, 0xFFFFFF);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        int page = container.pageStart() / TileMEPatternAssembly.PAGE_SIZE;
        if (page == requestedPage) requestedPage = -1;
        boolean ready = requestedPage < 0 && mc.player.inventory.getItemStack().isEmpty();
        previousPage.enabled = ready && page > 0;
        nextPage.enabled = ready && page + 1 < TileMEPatternAssembly.PAGES;

        // 缓冲槽真实数量超过 maxStackSize 时，先把显示数量临时压成 1，
        // 抑制原版绘制的钳制角标（如 "64"），真实数量由 overlay 绘制。
        int[] patchedSlots = null;
        int[] patchedCounts = null;
        int patchCount = 0;
        for (int i = BUFFER_START; !fluidMode && i < BUFFER_END; i++) {
            ItemStack stack = container.inventorySlots.get(i).getStack();
            if (!stack.isEmpty()
                    && container.getBufferHandler().getTrueCount(i - BUFFER_START) > stack.getMaxStackSize()) {
                if (patchedSlots == null) {
                    patchedSlots = new int[BUFFER_END - BUFFER_START];
                    patchedCounts = new int[BUFFER_END - BUFFER_START];
                }
                patchedSlots[patchCount] = i;
                patchedCounts[patchCount] = stack.getCount();
                stack.setCount(1);
                patchCount++;
            }
        }

        try {
            super.drawScreen(mouseX, mouseY, partialTicks);
        } finally {
            if (patchedSlots != null) {
                for (int i = 0; i < patchCount; i++) {
                    container.inventorySlots.get(patchedSlots[i]).getStack().setCount(patchedCounts[i]);
                }
            }
        }

        if (!fluidMode) drawBufferCountOverlays();
        drawBufferScrollbar();
        // "返还全部输入"按钮由 GuiButton 自行绘制，这里只补上按钮悬停提示
        if (returnButton != null && returnButton.isMouseOver()) {
            drawHoveringText(I18n.format("gui.mepatternassembly.return.tooltip"), mouseX, mouseY);
        }
        com.github.aeddddd.mmceaddition.network.PktPatternStatus st = container.status;
        if (st != null && mouseX >= guiLeft + 119 && mouseX < guiLeft + 169
                && mouseY >= guiTop + 199 && mouseY < guiTop + 235) {
            List<String> lines = new java.util.ArrayList<>();
            lines.add(I18n.format("gui.mepatternassembly.recipe", st.recipe.isEmpty() ? "-" : st.recipe));
            if (!st.product.isEmpty()) lines.add(I18n.format("gui.mepatternassembly.product", st.product));
            lines.add(I18n.format("gui.mepatternassembly.catalysts", st.catalysts));
            lines.add(I18n.format("gui.mepatternassembly.checks", st.parallel + "/" + st.maximum, st.failures));
            if (st.elapsed >= 0) lines.add(I18n.format("gui.mepatternassembly.elapsed", st.elapsed));
            if (!st.error.isEmpty()) lines.add("§c" + I18n.format(st.error));
            drawHoveringText(lines, mouseX, mouseY);
        } else renderHoveredToolTip(mouseX, mouseY);
    }

    /** 流体在背景层绘制，物品槽通过 isEnabled 隐藏。 */
    private void drawFluidBuffers() {
        int offset = container.getBufferScrollOffset();
        int perBuffer = SelectedSlotBufferHandler.SLOTS_PER_BUFFER;

        for (int i = 0; i < perBuffer; i++) {
            drawFluidInCell(BUFFER_START + i, container.getClientFluidInput(), offset + i);
            drawFluidInCell(BUFFER_START + perBuffer + i, container.getClientFluidOutput(), offset + i);
        }
    }

    private void drawFluidInCell(int slotIndex, List<ContainerMEPatternAssembly.FluidBufferEntry> fluids, int fluidIndex) {
        if (fluidIndex < 0 || fluidIndex >= fluids.size()) {
            return;
        }
        ContainerMEPatternAssembly.FluidBufferEntry entry = fluids.get(fluidIndex);
        Slot slot = container.inventorySlots.get(slotIndex);
        int x = guiLeft + slot.xPos;
        int y = guiTop + slot.yPos;

        net.minecraftforge.fluids.FluidStack sample = entry.variant.stack(1);
        ResourceLocation still = entry.fluid.getStill(sample);
        if (still == null) return;
        net.minecraft.client.renderer.texture.TextureAtlasSprite sprite =
                mc.getTextureMapBlocks().getAtlasSprite(still.toString());
        mc.getTextureManager().bindTexture(net.minecraft.client.renderer.texture.TextureMap.LOCATION_BLOCKS_TEXTURE);
        int color = entry.fluid.getColor(sample);
        GlStateManager.color(((color >> 16) & 0xFF) / 255.0F, ((color >> 8) & 0xFF) / 255.0F,
                (color & 0xFF) / 255.0F, 1.0F);
        drawTexturedModalRect(x, y, sprite, 16, 16);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);

        // 数量角标（与物品缓冲同一风格，0.5 倍缩放右下角）
        String text = formatCount(entry.amount);
        GlStateManager.pushMatrix();
        GlStateManager.translate(x, y, 300.0F);
        GlStateManager.scale(0.5F, 0.5F, 1.0F);
        GlStateManager.disableLighting();
        GlStateManager.disableDepth();
        fontRenderer.drawStringWithShadow(text, 32 - fontRenderer.getStringWidth(text), 24, 0xFFFFFF);
        GlStateManager.enableDepth();
        GlStateManager.enableLighting();
        GlStateManager.popMatrix();
    }

    /** 缓冲面板底部的滚动指示条：仅在内容超出一页时显示。 */
    private void drawBufferScrollbar() {
        int max = container.getMaxBufferScrollOffset();
        if (max <= 0) {
            return;
        }
        int trackX = guiLeft + 181;
        int trackY = guiTop + 228;
        int trackH = 69;
        drawRect(trackX, trackY, trackX + trackH, trackY + 3, 0xFF1A1A1A);
        int visible = SelectedSlotBufferHandler.SLOTS_PER_BUFFER;
        int thumbH = Math.max(12, trackH * visible / (max + visible));
        int thumbX = trackX + (trackH - thumbH) * container.getBufferScrollOffset() / max;
        drawRect(thumbX, trackY, thumbX + thumbH, trackY + 3, 0xFFC6C6C6);
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0) {
            return;
        }
        int mouseX = Mouse.getEventX() * this.width / this.mc.displayWidth;
        int mouseY = this.height - Mouse.getEventY() * this.height / this.mc.displayHeight - 1;
        if (mouseX >= guiLeft + 7 && mouseX < guiLeft + 169 && mouseY >= guiTop + 27 && mouseY < guiTop + 99) {
            changePage(wheel > 0 ? -1 : 1);
            return;
        }
        // 仅当鼠标悬停在右侧缓冲面板上时滚动缓冲视图
        if (mouseX < guiLeft + 180 || mouseX >= guiLeft + 252
                || mouseY < guiTop + 8 || mouseY >= guiTop + GUI_HEIGHT - BORDER_HEIGHT) {
            return;
        }
        int current = container.getBufferScrollOffset();
        int max = container.getMaxBufferScrollOffset();
        int next = Math.max(0, Math.min(max, current + (wheel > 0 ? -4 : 4)));
        if (next != current) {
            container.setBufferScrollOffset(next);
            PacketHandler.INSTANCE.sendToServer(new PktMEPatternAssemblyScroll(next, assembly.getPos(), container.windowId));
        }
    }

    /**
     * 在缓冲槽右下角绘制真实数量（0.5 倍缩放）。
     * 仅当真实数量超过显示上限（maxStackSize）时绘制，否则原版角标已经准确。
     */
    private void drawBufferCountOverlays() {
        for (int i = BUFFER_START; i < BUFFER_END; i++) {
            Slot slot = container.inventorySlots.get(i);
            ItemStack stack = slot.getStack();
            if (stack.isEmpty()) {
                continue;
            }
            long trueCount = container.getBufferHandler().getTrueCount(i - BUFFER_START);
            if (trueCount <= stack.getMaxStackSize()) {
                continue;
            }
            String text = formatCount(trueCount);
            GlStateManager.pushMatrix();
            GlStateManager.translate(guiLeft + slot.xPos, guiTop + slot.yPos, 300.0F);
            GlStateManager.scale(0.5F, 0.5F, 1.0F);
            GlStateManager.disableLighting();
            GlStateManager.disableDepth();
            fontRenderer.drawStringWithShadow(text, 32 - fontRenderer.getStringWidth(text), 24, 0xFFFFFF);
            GlStateManager.enableDepth();
            GlStateManager.enableLighting();
            GlStateManager.popMatrix();
        }
    }

    /** 大数量的紧凑格式化：一万以内精确显示，超出用 k/M/G 后缀。 */
    private static String formatCount(long count) {
        if (count < 10000L) {
            return Long.toString(count);
        }
        if (count < 1000000L) {
            return (count / 1000L) + "k";
        }
        if (count < 1000000000L) {
            return (count / 1000000L) + "M";
        }
        return (count / 1000000000L) + "G";
    }

    @Override
    protected void renderHoveredToolTip(int mouseX, int mouseY) {
        Slot hovered = getSlotUnderMouse();
        // 流体视图：缓冲格显示流体 tooltip，物品缓冲槽的 tooltip 一律抑制
        if (fluidMode) {
            for (int i = BUFFER_START; i < BUFFER_END; i++) {
                Slot cell = container.inventorySlots.get(i);
                if (isPointInRegion(cell.xPos, cell.yPos, 16, 16, mouseX, mouseY)) {
                    renderFluidTooltip(cell, mouseX, mouseY);
                    return;
                }
            }
            super.renderHoveredToolTip(mouseX, mouseY);
            return;
        }
        if (hovered instanceof ContainerMEPatternAssembly.BufferSlot && hovered.getHasStack()) {
            ItemStack stack = hovered.getStack();
            long trueCount = container.getBufferHandler().getTrueCount(
                    hovered.slotNumber - BUFFER_START);
            if (trueCount > stack.getMaxStackSize()) {
                List<String> tooltip = stack.getTooltip(mc.player, mc.gameSettings.advancedItemTooltips
                        ? ITooltipFlag.TooltipFlags.ADVANCED : ITooltipFlag.TooltipFlags.NORMAL);
                tooltip.add(1, I18n.format("gui.mepatternassembly.count", trueCount));
                FontRenderer font = stack.getItem().getFontRenderer(stack);
                drawHoveringText(tooltip, mouseX, mouseY, font == null ? fontRenderer : font);
                return;
            }
        }
        super.renderHoveredToolTip(mouseX, mouseY);
    }

    /** 流体视图下缓冲格的 tooltip：流体本地化名称 + 精确数量（mB）。 */
    private void renderFluidTooltip(Slot hovered, int mouseX, int mouseY) {
        int perBuffer = SelectedSlotBufferHandler.SLOTS_PER_BUFFER;
        int idx = hovered.slotNumber - BUFFER_START;
        List<ContainerMEPatternAssembly.FluidBufferEntry> fluids = idx < perBuffer
                ? container.getClientFluidInput() : container.getClientFluidOutput();
        int fluidIndex = (idx < perBuffer ? idx : idx - perBuffer) + container.getBufferScrollOffset();
        if (fluidIndex < 0 || fluidIndex >= fluids.size()) {
            return;
        }
        ContainerMEPatternAssembly.FluidBufferEntry entry = fluids.get(fluidIndex);
        List<String> tooltip = new java.util.ArrayList<>();
        net.minecraftforge.fluids.FluidStack fluid = entry.variant.stack(1);
        tooltip.add(entry.fluid.getLocalizedName(fluid));
        if (fluid.tag != null) tooltip.add(fontRenderer.trimStringToWidth("§7" + fluid.tag, 220));
        tooltip.add(net.minecraft.util.text.TextFormatting.GRAY
                + I18n.format("gui.mepatternassembly.fluidcount", entry.amount));
        drawHoveringText(tooltip, mouseX, mouseY);
    }

    @Override
    protected void handleMouseClick(Slot slot, int slotId, int button, net.minecraft.inventory.ClickType type) {
        if (requestedPage >= 0) return;
        if (fluidMode && (slot instanceof ContainerMEPatternAssembly.BufferSlot
                || slotId >= BUFFER_START && slotId < BUFFER_END)) return;
        super.handleMouseClick(slot, slotId, button, type);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        if (requestedPage >= 0) return;
        // "物品/流体"视图切换按钮（左键）
        if (mouseButton == 0
                && mouseX >= guiLeft + MODE_BTN_X && mouseX < guiLeft + MODE_BTN_X + MODE_BTN_W
                && mouseY >= guiTop + MODE_BTN_Y && mouseY < guiTop + MODE_BTN_Y + MODE_BTN_H) {
            fluidMode = !fluidMode;
            for (int i = BUFFER_START; i < BUFFER_END; i++)
                ((ContainerMEPatternAssembly.BufferSlot) container.inventorySlots.get(i)).hidden = fluidMode;
            return;
        }

        // 流体视图下吞掉右侧缓冲面板上的点击：
        // 面板格子下仍是物品缓冲槽，直接放行会对不可见的物品执行取出操作。
        if (fluidMode
                && mouseX >= guiLeft + 180 && mouseX < guiLeft + 252
                && mouseY >= guiTop + 8 && mouseY < guiTop + GUI_HEIGHT - BORDER_HEIGHT) {
            return;
        }

        if (mouseButton == 2) { // 鼠标中键：切换右侧面板/催化剂显示的目标样板槽
            Slot hovered = getSlotUnderMouse();
            // 注意：不能用 slot.inventory 判断（SlotItemHandler 的 inventory 是共享空壳），
            // 这里用 slotNumber（槽在容器中的序号），样板槽固定为前 36 个。
            if (hovered != null && hovered.slotNumber >= 0
                    && hovered.slotNumber < ContainerMEPatternAssembly.PATTERNS) {
                int slotIndex = container.pageStart() + hovered.slotNumber;
                PacketHandler.INSTANCE.sendToServer(
                        new PktMEPatternAssemblySelect(slotIndex, assembly.getPos(), container.windowId));
                return;
            }
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }
}
