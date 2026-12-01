package com.probot;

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

    private final Page page;

    public TargetMenu() {
        this(Page.MAIN);
    }

    private TargetMenu(Page page) {
        super(Component.literal(page == Page.MAIN ? "ProBot Menu" : "ProBot Settings"));
        this.page = page;
    }

    @Override
    protected void init() {
        int centerX = this.width / 2;
        int startY = this.height / 2 - 75;

        if (page == Page.MAIN) {
            // Row 1: Auto CPVP BOT + [Settings]
            this.addRenderableWidget(Button.builder(
                    cpvpLabel(),
                    button -> {
                        CombatMode.toggleSword();
                        this.rebuildWidgets();
                    }
            ).bounds(centerX - 115, startY, 155, 20).build());

            this.addRenderableWidget(Button.builder(
                    Component.literal("[Settings]"),
                    button -> this.minecraft.setScreen(new TargetMenu(Page.SWORD_SETTINGS))
            ).bounds(centerX + 45, startY, 70, 20).build());

            // Row 2: Auto CRYSTAL PVP BOT + [Settings]
            this.addRenderableWidget(Button.builder(
                    crystalLabel(),
                    button -> {
                        CombatMode.toggleCrystal();
                        this.rebuildWidgets();
                    }
            ).bounds(centerX - 115, startY + 26, 155, 20).build());

            this.addRenderableWidget(Button.builder(
                    Component.literal("[Settings]"),
                    button -> this.minecraft.setScreen(new TargetMenu(Page.CRYSTAL_SETTINGS))
            ).bounds(centerX + 45, startY + 26, 70, 20).build());

            // Row 3: Auto Mace Bot + [Settings]
            this.addRenderableWidget(Button.builder(
                    maceLabel(),
                    button -> {
                        CombatMode.toggleMace();
                        this.rebuildWidgets();
                    }
            ).bounds(centerX - 115, startY + 52, 155, 20).build());

            this.addRenderableWidget(Button.builder(
                    Component.literal("[Settings]"),
                    button -> this.minecraft.setScreen(new TargetMenu(Page.MACE_SETTINGS))
            ).bounds(centerX + 45, startY + 52, 70, 20).build());

            // Row 4: Auto Totem + [Settings]
            this.addRenderableWidget(Button.builder(
                    toggleLabel("Auto Totem", TargetSettings.autoTotem),
                    button -> {
                        TargetSettings.autoTotem = !TargetSettings.autoTotem;
                        button.setMessage(toggleLabel("Auto Totem", TargetSettings.autoTotem));
                    }
            ).bounds(centerX - 115, startY + 78, 155, 20).build());

            this.addRenderableWidget(Button.builder(
                    Component.literal("[Settings]"),
                    button -> this.minecraft.setScreen(new TargetMenu(Page.TOTEM_SETTINGS))
            ).bounds(centerX + 45, startY + 78, 70, 20).build());

            // Done Button
            this.addRenderableWidget(Button.builder(
                    Component.literal("Done"),
                    button -> this.onClose()
            ).bounds(centerX - 115, startY + 108, 230, 20).build());
        } else if (page == Page.MACE_SETTINGS) {
            int x = centerX - 110;
            int nextY = startY;

            this.addRenderableWidget(Button.builder(
                    toggleLabel("Player Only", TargetSettings.macePlayersOnly),
                    button -> {
                        TargetSettings.macePlayersOnly = !TargetSettings.macePlayersOnly;
                        button.setMessage(toggleLabel("Player Only", TargetSettings.macePlayersOnly));
                    }
            ).bounds(x, nextY, 220, 20).build());
            nextY += 26;

            this.addRenderableWidget(Button.builder(
                    toggleLabel("Mob Only", TargetSettings.maceMobsOnly),
                    button -> {
                        TargetSettings.maceMobsOnly = !TargetSettings.maceMobsOnly;
                        button.setMessage(toggleLabel("Mob Only", TargetSettings.maceMobsOnly));
                    }
            ).bounds(x, nextY, 220, 20).build());
            nextY += 32;

            this.addRenderableWidget(Button.builder(
                    Component.literal("Back"),
                    button -> this.minecraft.setScreen(new TargetMenu(Page.MAIN))
            ).bounds(x, nextY, 220, 20).build());
        } else if (page == Page.TOTEM_SETTINGS) {
            int x = centerX - 110;
            int nextY = startY + 10;

            this.addRenderableWidget(Button.builder(
                    totemDelayLabel(),
                    button -> {
                        TargetSettings.totemDelay = TargetSettings.totemDelay.next();
                        button.setMessage(totemDelayLabel());
                    }
            ).bounds(x, nextY, 220, 20).build());
            nextY += 32;

            this.addRenderableWidget(Button.builder(
                    Component.literal("Back"),
                    button -> this.minecraft.setScreen(new TargetMenu(Page.MAIN))
            ).bounds(x, nextY, 220, 20).build());
        } else {
            int x = centerX - 110;
            int nextY = startY - 15;

            this.addRenderableWidget(Button.builder(
                    toggleLabel("Target Nearest Only", TargetSettings.nearestOnly),
                    button -> {
                        TargetSettings.nearestOnly = !TargetSettings.nearestOnly;
                        button.setMessage(toggleLabel("Target Nearest Only", TargetSettings.nearestOnly));
                    }
            ).bounds(x, nextY, 220, 20).build());
            nextY += 24;

            this.addRenderableWidget(Button.builder(
                    toggleLabel("Target Players", TargetSettings.players),
                    button -> {
                        TargetSettings.players = !TargetSettings.players;
                        button.setMessage(toggleLabel("Target Players", TargetSettings.players));
                    }
            ).bounds(x, nextY, 220, 20).build());
            nextY += 24;

            this.addRenderableWidget(Button.builder(
                    toggleLabel("Target Mobs", TargetSettings.mobs),
                    button -> {
                        TargetSettings.mobs = !TargetSettings.mobs;
                        button.setMessage(toggleLabel("Target Mobs", TargetSettings.mobs));
                    }
            ).bounds(x, nextY, 220, 20).build());
            nextY += 24;

            if (page == Page.SWORD_SETTINGS) {
                this.addRenderableWidget(Button.builder(
                        toggleLabel("Auto Web (1 Web Only)", TargetSettings.autoWeb),
                        button -> {
                            TargetSettings.autoWeb = !TargetSettings.autoWeb;
                            button.setMessage(toggleLabel("Auto Web (1 Web Only)", TargetSettings.autoWeb));
                        }
                ).bounds(x, nextY, 220, 20).build());
                nextY += 24;

                this.addRenderableWidget(Button.builder(
                        toggleLabel("Low HP Web + Run + Gap", TargetSettings.autoRunAndGap),
                        button -> {
                            TargetSettings.autoRunAndGap = !TargetSettings.autoRunAndGap;
                            button.setMessage(toggleLabel("Low HP Web + Run + Gap", TargetSettings.autoRunAndGap));
                        }
                ).bounds(x, nextY, 220, 20).build());
                nextY += 24;
            }

            if (page == Page.CRYSTAL_SETTINGS) {
                this.addRenderableWidget(Button.builder(
                        toggleLabel("Auto Pearl", TargetSettings.autoPearl),
                        button -> {
                            TargetSettings.autoPearl = !TargetSettings.autoPearl;
                            button.setMessage(toggleLabel("Auto Pearl", TargetSettings.autoPearl));
                        }
                ).bounds(x, nextY, 220, 20).build());
                nextY += 24;

                this.addRenderableWidget(Button.builder(
                        toggleLabel("Auto Obsidian", TargetSettings.autoObsidian),
                        button -> {
                            TargetSettings.autoObsidian = !TargetSettings.autoObsidian;
                            button.setMessage(toggleLabel("Auto Obsidian", TargetSettings.autoObsidian));
                        }
                ).bounds(x, nextY, 220, 20).build());
                nextY += 24;

                this.addRenderableWidget(Button.builder(
                        toggleLabel("Auto Anchor (Stuck/Close)", TargetSettings.autoAnchor),
                        button -> {
                            TargetSettings.autoAnchor = !TargetSettings.autoAnchor;
                            button.setMessage(toggleLabel("Auto Anchor (Stuck/Close)", TargetSettings.autoAnchor));
                        }
                ).bounds(x, nextY, 220, 20).build());
                nextY += 24;
            }

            this.addRenderableWidget(Button.builder(
                    Component.literal("Back"),
                    button -> this.minecraft.setScreen(new TargetMenu(Page.MAIN))
            ).bounds(x, nextY + 6, 220, 20).build());
        }
    }

    private static Component cpvpLabel() {
        boolean on = CombatMode.get() == CombatMode.Mode.SWORD;
        return Component.literal("Auto CPVP BOT: " + (on ? "ON" : "OFF"));
    }

    private static Component crystalLabel() {
        boolean on = CombatMode.get() == CombatMode.Mode.CRYSTAL;
        return Component.literal("Auto CRYSTAL PVP BOT: " + (on ? "ON" : "OFF"));
    }

    private static Component maceLabel() {
        boolean on = CombatMode.get() == CombatMode.Mode.MACE;
        return Component.literal("Auto Mace Bot: " + (on ? "ON" : "OFF"));
    }

    private static Component totemDelayLabel() {
        return Component.literal("Totem Speed: " + TargetSettings.totemDelay.getLabel());
    }

    private static Component toggleLabel(String name, boolean enabled) {
        return Component.literal(name + ": " + (enabled ? "ON" : "OFF"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
