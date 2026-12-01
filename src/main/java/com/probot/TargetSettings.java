package com.probot;

public final class TargetSettings {
    // Shared settings for CPVP & Crystal Bot
    public static boolean nearestOnly = true;
    public static boolean players = true;
    public static boolean mobs = false;

    // Crystal Bot settings
    public static boolean autoPearl = true;
    public static boolean autoObsidian = true;
    public static boolean autoAnchor = true;

    // Auto Mace Bot settings (Player Only / Mob Only)
    public static boolean macePlayersOnly = true;
    public static boolean maceMobsOnly = false;

    // Auto Totem (2 seconds)
    public static boolean autoTotem = true;

    private TargetSettings() {}
}
