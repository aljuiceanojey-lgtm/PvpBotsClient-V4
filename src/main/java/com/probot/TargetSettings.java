package com.probot;

public class TargetSettings {
    public enum TotemDelay {
        MS_1("1ms", 1),
        SEC_1("1s", 20),
        SEC_2("2s", 40);

        public final String label;
        public final int ticks;

        TotemDelay(String label, int ticks) {
            this.label = label;
            this.ticks = ticks;
        }

        public TotemDelay next() {
            TotemDelay[] vals = values();
            return vals[(this.ordinal() + 1) % vals.length];
        }
    }

    // General Target Settings
    public static boolean nearestOnly = true;
    public static boolean players = true;
    public static boolean mobs = false;

    // CPVP Sword Settings
    public static boolean autoWeb = true;
    public static boolean autoRunAndGap = true;

    // Crystal PvP Settings
    public static boolean autoPearl = true;
    public static boolean autoObsidian = true;
    public static boolean autoAnchor = true;

    // Mace Bot Settings
    public static boolean macePlayersOnly = true;
    public static boolean maceMobsOnly = false;

    // Auto Totem Settings
    public static boolean autoTotem = true;
    public static TotemDelay totemDelay = TotemDelay.MS_1;
}
