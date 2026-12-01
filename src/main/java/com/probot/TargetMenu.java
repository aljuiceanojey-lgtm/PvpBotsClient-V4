package com.probot;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class TargetMenu extends Screen {
    private final boolean crystalSettingsMode;
    private final boolean inSettings;

    public TargetMenu() {
        this(false, false);
    }

    private TargetMenu(boolean inSettings, boolean crystalSettingsMode) {
        super(Component.literal(inSettings ? "ProBot Settings" : "ProBot Menu"));
        this.inSettings = inSettings;
        this.crystalSettingsMode = crystalSettingsMode;
    }

    @Override
    protected void init() {
        int centerX = this.width / 2;
        int startY = this.height / 2 - 55;

        if (!inSettings) {
            // Row 1: Auto CPVP BOT (Sword) + [Settings]
            this.addRenderableWidget(Button.builder(
                    cpvpLabel(),
                    button -> {
                        CombatMode.toggleSword();
                        this.rebuildWidgets();
                    }
            ).bounds(centerX - 115, startY, 155, 20).build());

            this.addRenderableWidget(Button.builder(
                    Component.literal("[Settings]"),
                    button -> this.minecraft.setScreen(new TargetMenu(true, false))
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
                    button -> this.minecraft.setScreen(new TargetMenu(true, true))
            ).bounds(centerX + 45, startY + 26, 70, 20).build());

            // Done Button
            this.addRenderableWidget(Button.builder(
                    Component.literal("Done"),
                    button -> this.onClose()
            ).bounds(centerX - 115, startY + 60, 230, 20).build());
        } else {
            int x = centerX - 100;

            // Shared Target Settings
            this.addRenderableWidget(Button.builder(
                    toggleLabel("Target Nearest Only", TargetSettings.nearestOnly),
                    button -> {
                        TargetSettings.nearestOnly = !TargetSettings.nearestOnly;
                        button.setMessage(toggleLabel("Target Nearest Only", TargetSettings.nearestOnly));
                    }
            ).bounds(x, startY - 20, 200, 20).build());

            this.addRenderableWidget(Button.builder(
                    toggleLabel("Target Players", TargetSettings.players),
                    button -> {
                        TargetSettings.players = !TargetSettings.players;
                        button.setMessage(toggleLabel("Target Players", TargetSettings.players));
                    }
            ).bounds(x, startY + 4, 200, 20).build());

            this.addRenderableWidget(Button.builder(
                    toggleLabel("Target Mobs", TargetSettings.mobs),
                    button -> {
                        TargetSettings.mobs = !TargetSettings.mobs;
                        button.setMessage(toggleLabel("Target Mobs", TargetSettings.mobs));
                    }
            ).bounds(x, startY + 28, 200, 20).build());

            int nextY = startY + 52;

            // Extra settings when clicking [Settings] on Auto CRYSTAL PVP BOT
            if (crystalSettingsMode) {
                this.addRenderableWidget(Button.builder(
                        toggleLabel("Auto Pearl", TargetSettings.autoPearl),
                        button -> {
                            TargetSettings.autoPearl = !TargetSettings.autoPearl;
                            button.setMessage(toggleLabel("Auto Pearl", TargetSettings.autoPearl));
                        }
                ).bounds(x, nextY, 200, 20).build());
                nextY += 24;

                this.addRenderableWidget(Button.builder(
                        toggleLabel("Auto Obsidian", TargetSettings.autoObsidian),
                        button -> {
                            TargetSettings.autoObsidian = !TargetSettings.autoObsidian;
                            button.setMessage(toggleLabel("Auto Obsidian", TargetSettings.autoObsidian));
                        }
                ).bounds(x, nextY, 200, 20).build());
                nextY += 24;

                this.addRenderableWidget(Button.builder(
                        toggleLabel("Auto Anchor", TargetSettings.autoAnchor),
                        button -> {
                            TargetSettings.autoAnchor = !TargetSettings.autoAnchor;
                            button.setMessage(toggleLabel("Auto Anchor", TargetSettings.autoAnchor));
                        }
                ).bounds(x, nextY, 200, 20).build());
                nextY += 24;
            }

            // Back Button
            this.addRenderableWidget(Button.builder(
                    Component.literal("Back"),
                    button -> this.minecraft.setScreen(new TargetMenu(false, false))
            ).bounds(x, nextY + 6, 200, 20).build());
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

    private static Component toggleLabel(String name, boolean enabled) {
        return Component.literal(name + ": " + (enabled ? "ON" : "OFF"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
