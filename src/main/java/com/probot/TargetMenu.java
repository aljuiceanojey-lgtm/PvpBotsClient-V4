package com.probot;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class TargetMenu extends Screen {
    private enum Page {
        MAIN,
        SWORD_SETTINGS,
        CRYSTAL_SETTINGS,
        MACE_SETTINGS,
        TOTEM_SETTINGS
    }

    private Page currentPage = Page.MAIN;

    public TargetMenu() {
        super(Component.literal("PROBOT CLIENT"));
    }

    @Override
    protected void init() {
        this.clearWidgets();

        int cx = this.width / 2;
        int topY = this.height / 2 - 92;

        // Top Client Navigation Tabs
        addTopClientTabs(cx, topY);

        int contentY = topY + 34;

        switch (currentPage) {
            case MAIN -> initMainClientPage(cx, contentY);
            case SWORD_SETTINGS -> initSwordClientPage(cx, contentY);
            case CRYSTAL_SETTINGS -> initCrystalClientPage(cx, contentY);
            case MACE_SETTINGS -> initMaceClientPage(cx, contentY);
            case TOTEM_SETTINGS -> initTotemClientPage(cx, contentY);
        }
    }

    private void addTopClientTabs(int cx, int topY) {
        int startX = cx - 170;
        this.addRenderableWidget(Button.builder(Component.literal("MODULES"), b -> {
            currentPage = Page.MAIN;
            this.init();
        }).bounds(startX, topY, 64, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("CPVP"), b -> {
            currentPage = Page.SWORD_SETTINGS;
            this.init();
        }).bounds(startX + 68, topY, 64, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("CRYSTAL"), b -> {
            currentPage = Page.CRYSTAL_SETTINGS;
            this.init();
        }).bounds(startX + 136, topY, 68, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("MACE"), b -> {
            currentPage = Page.MACE_SETTINGS;
            this.init();
        }).bounds(startX + 208, topY, 64, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("TOTEM"), b -> {
            currentPage = Page.TOTEM_SETTINGS;
            this.init();
        }).bounds(startX + 276, topY, 64, 20).build());
    }

    private void initMainClientPage(int cx, int y) {
        // 1. Auto CPVP Sword Module Card
        this.addRenderableWidget(Button.builder(
            Component.literal("Auto CPVP Sword  [" + (CombatMode.isSwordMode() ? "ENABLED" : "DISABLED") + "]"),
            b -> {
                CombatMode.toggleSword();
                this.init();
            }
        ).bounds(cx - 145, y, 225, 22).build());

        this.addRenderableWidget(Button.builder(Component.literal("CFG"), b -> {
            currentPage = Page.SWORD_SETTINGS;
            this.init();
        }).bounds(cx + 85, y, 60, 22).build());

        // 2. Auto Crystal Module Card
        this.addRenderableWidget(Button.builder(
            Component.literal("Auto Crystal PvP  [" + (CombatMode.isCrystalMode() ? "ENABLED" : "DISABLED") + "]"),
            b -> {
                CombatMode.toggleCrystal();
                this.init();
            }
        ).bounds(cx - 145, y + 28, 225, 22).build());

        this.addRenderableWidget(Button.builder(Component.literal("CFG"), b -> {
            currentPage = Page.CRYSTAL_SETTINGS;
            this.init();
        }).bounds(cx + 85, y + 28, 60, 22).build());

        // 3. Auto High Elytra-Mace Module Card
        this.addRenderableWidget(Button.builder(
            Component.literal("Auto Elytra Mace  [" + (CombatMode.isMaceMode() ? "ENABLED" : "DISABLED") + "]"),
            b -> {
                CombatMode.toggleMace();
                this.init();
            }
        ).bounds(cx - 145, y + 56, 225, 22).build());

        this.addRenderableWidget(Button.builder(Component.literal("CFG"), b -> {
            currentPage = Page.MACE_SETTINGS;
            this.init();
        }).bounds(cx + 85, y + 56, 60, 22).build());

        // 4. Auto Totem Module Card
        this.addRenderableWidget(Button.builder(
            Component.literal("Auto Totem (" + TargetSettings.totemDelay.label + ")  [" + (TargetSettings.autoTotem ? "ENABLED" : "DISABLED") + "]"),
            b -> {
                TargetSettings.autoTotem = !TargetSettings.autoTotem;
                this.init();
            }
        ).bounds(cx - 145, y + 84, 225, 22).build());

        this.addRenderableWidget(Button.builder(Component.literal("CFG"), b -> {
            currentPage = Page.TOTEM_SETTINGS;
            this.init();
        }).bounds(cx + 85, y + 84, 60, 22).build());

        // Close Client GUI Button
        this.addRenderableWidget(Button.builder(Component.literal("CLOSE CLIENT MENU"), b -> this.onClose())
            .bounds(cx - 90, y + 118, 180, 20).build());
    }

    private void initSwordClientPage(int cx, int y) {
        this.addRenderableWidget(Button.builder(
            Component.literal("Target Nearest Only: " + (TargetSettings.nearestOnly ? "ON" : "OFF")),
            b -> { TargetSettings.nearestOnly = !TargetSettings.nearestOnly; this.init(); }
        ).bounds(cx - 130, y, 260, 20).build());

        this.addRenderableWidget(Button.builder(
            Component.literal("Target Players: " + (TargetSettings.players ? "ON" : "OFF")),
            b -> { TargetSettings.players = !TargetSettings.players; this.init(); }
        ).bounds(cx - 130, y + 24, 127, 20).build());

        this.addRenderableWidget(Button.builder(
            Component.literal("Target Mobs: " + (TargetSettings.mobs ? "ON" : "OFF")),
            b -> { TargetSettings.mobs = !TargetSettings.mobs; this.init(); }
        ).bounds(cx + 3, y + 24, 127, 20).build());

        this.addRenderableWidget(Button.builder(
            Component.literal("Auto Web (1 Web Only): " + (TargetSettings.autoWeb ? "ON" : "OFF")),
            b -> { TargetSettings.autoWeb = !TargetSettings.autoWeb; this.init(); }
        ).bounds(cx - 130, y + 48, 260, 20).build());

        this.addRenderableWidget(Button.builder(
            Component.literal("Low HP Web + Run + Gap: " + (TargetSettings.autoRunAndGap ? "ON" : "OFF")),
            b -> { TargetSettings.autoRunAndGap = !TargetSettings.autoRunAndGap; this.init(); }
        ).bounds(cx - 130, y + 72, 260, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("<- BACK TO MODULES"), b -> {
            currentPage = Page.MAIN;
            this.init();
        }).bounds(cx - 90, y + 106, 180, 20).build());
    }

    private void initCrystalClientPage(int cx, int y) {
        this.addRenderableWidget(Button.builder(
            Component.literal("Target Players: " + (TargetSettings.players ? "ON" : "OFF")),
            b -> { TargetSettings.players = !TargetSettings.players; this.init(); }
        ).bounds(cx - 130, y, 127, 20).build());

        this.addRenderableWidget(Button.builder(
            Component.literal("Target Mobs: " + (TargetSettings.mobs ? "ON" : "OFF")),
            b -> { TargetSettings.mobs = !TargetSettings.mobs; this.init(); }
        ).bounds(cx + 3, y, 127, 20).build());

        this.addRenderableWidget(Button.builder(
            Component.literal("Safe Path Auto Pearl: " + (TargetSettings.autoPearl ? "ON" : "OFF")),
            b -> { TargetSettings.autoPearl = !TargetSettings.autoPearl; this.init(); }
        ).bounds(cx - 130, y + 24, 260, 20).build());

        this.addRenderableWidget(Button.builder(
            Component.literal("Smart Auto Obsidian: " + (TargetSettings.autoObsidian ? "ON" : "OFF")),
            b -> { TargetSettings.autoObsidian = !TargetSettings.autoObsidian; this.init(); }
        ).bounds(cx - 130, y + 48, 260, 20).build());

        this.addRenderableWidget(Button.builder(
            Component.literal("Safe Hole Auto Anchor: " + (TargetSettings.autoAnchor ? "ON" : "OFF")),
            b -> { TargetSettings.autoAnchor = !TargetSettings.autoAnchor; this.init(); }
        ).bounds(cx - 130, y + 72, 260, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("<- BACK TO MODULES"), b -> {
            currentPage = Page.MAIN;
            this.init();
        }).bounds(cx - 90, y + 106, 180, 20).build());
    }

    private void initMaceClientPage(int cx, int y) {
        this.addRenderableWidget(Button.builder(
            Component.literal("Mace Target Players: " + (TargetSettings.macePlayersOnly ? "ON" : "OFF")),
            b -> { TargetSettings.macePlayersOnly = !TargetSettings.macePlayersOnly; this.init(); }
        ).bounds(cx - 130, y + 10, 260, 22).build());

        this.addRenderableWidget(Button.builder(
            Component.literal("Mace Target Mobs: " + (TargetSettings.maceMobsOnly ? "ON" : "OFF")),
            b -> { TargetSettings.maceMobsOnly = !TargetSettings.maceMobsOnly; this.init(); }
        ).bounds(cx - 130, y + 38, 260, 22).build());

        this.addRenderableWidget(Button.builder(Component.literal("<- BACK TO MODULES"), b -> {
            currentPage = Page.MAIN;
            this.init();
        }).bounds(cx - 90, y + 96, 180, 20).build());
    }

    private void initTotemClientPage(int cx, int y) {
        this.addRenderableWidget(Button.builder(
            Component.literal("Auto Totem: " + (TargetSettings.autoTotem ? "ENABLED" : "DISABLED")),
            b -> { TargetSettings.autoTotem = !TargetSettings.autoTotem; this.init(); }
        ).bounds(cx - 130, y + 10, 260, 22).build());

        this.addRenderableWidget(Button.builder(
            Component.literal("Totem Swap Speed: " + TargetSettings.totemDelay.label + " (Click to Cycle)"),
            b -> { TargetSettings.totemDelay = TargetSettings.totemDelay.next(); this.init(); }
        ).bounds(cx - 130, y + 38, 260, 22).build());

        this.addRenderableWidget(Button.builder(Component.literal("<- BACK TO MODULES"), b -> {
            currentPage = Page.MAIN;
            this.init();
        }).bounds(cx - 90, y + 96, 180, 20).build());
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float delta) {
        int cx = this.width / 2;
        int topY = this.height / 2 - 92;
        int boxLeft = cx - 180;
        int boxRight = cx + 180;
        int boxTop = topY - 30;
        int boxBottom = topY + 186;

        // Render vanilla buttons & background first
        super.render(guiGraphics, mouseX, mouseY, delta);

        // Client Window Top Banner & Neon Border Frame (drawn around buttons)
        guiGraphics.fill(boxLeft, boxTop, boxRight, topY - 4, 0xE610141F);
        guiGraphics.fill(boxLeft, boxTop, boxRight, boxTop + 2, 0xFF00E5FF); // Cyan neon top border
        guiGraphics.fill(boxLeft, boxBottom - 2, boxRight, boxBottom, 0xFF00E5FF); // Cyan neon bottom border
        guiGraphics.fill(boxLeft, boxTop, boxLeft + 2, boxBottom, 0xFF00E5FF); // Left neon border
        guiGraphics.fill(boxRight - 2, boxTop, boxRight, boxBottom, 0xFF00E5FF); // Right neon border

        // Active Tab Underline Indicator
        int tabIndex = currentPage.ordinal();
        int tabX = (cx - 170) + (tabIndex * 68);
        guiGraphics.fill(tabX, topY + 21, tabX + 64, topY + 23, 0xFF00FF88);

        // Client Title Header
        String pageTitle = switch (currentPage) {
            case MAIN -> "PROBOT CLIENT v2.0  //  MAIN MODULES";
            case SWORD_SETTINGS -> "PROBOT CLIENT  //  CPVP SWORD CONFIG";
            case CRYSTAL_SETTINGS -> "PROBOT CLIENT  //  CRYSTAL PVP CONFIG";
            case MACE_SETTINGS -> "PROBOT CLIENT  //  HIGH ELYTRA-MACE CONFIG";
            case TOTEM_SETTINGS -> "PROBOT CLIENT  //  AUTO TOTEM CONFIG";
        };
        guiGraphics.drawCenteredString(this.font, Component.literal(pageTitle), cx, boxTop + 9, 0xFF00E5FF);

        // LED Status Bars on Main Page
        if (currentPage == Page.MAIN) {
            int contentY = topY + 34;
            drawLedBar(guiGraphics, cx - 152, contentY, CombatMode.isSwordMode());
            drawLedBar(guiGraphics, cx - 152, contentY + 28, CombatMode.isCrystalMode());
            drawLedBar(guiGraphics, cx - 152, contentY + 56, CombatMode.isMaceMode());
            drawLedBar(guiGraphics, cx - 152, contentY + 84, TargetSettings.autoTotem);
        }

        // Client Bottom Status HUD Bar
        guiGraphics.fill(boxLeft + 2, boxBottom - 20, boxRight - 2, boxBottom - 2, 0xE610141F);
        String statusText = "ACTIVE MODE: " + CombatMode.CURRENT.name()
            + "   |   TOTEM: " + (TargetSettings.autoTotem ? TargetSettings.totemDelay.label : "OFF")
            + "   |   MENU KEY: [C / R-SHIFT]";
        guiGraphics.drawCenteredString(this.font, Component.literal(statusText), cx, boxBottom - 15, 0xFFA0F0FF);
    }

    private void drawLedBar(GuiGraphics guiGraphics, int x, int y, boolean active) {
        int color = active ? 0xFF00FF66 : 0xFFFF3355;
        guiGraphics.fill(x, y, x + 4, y + 22, color);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
