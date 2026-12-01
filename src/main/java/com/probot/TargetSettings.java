package com.probot;

public final class TargetSettings {
    public enum TotemDelay {
        MS_1("1ms", 1),
        SEC_1("1s", 20),
        SEC_2("2s", 40);

        private final String label;
        private final int ticks;

        TotemDelay(String label, int ticks) {
            this.label = label;
            this.ticks = ticks;
        }

        public String getLabel() {
            return label;
        }

        public int getTicks() {
            return ticks;
        }

        public TotemDelay next() {
            TotemDelay[] vals = values();
            return vals[(this.ordinal() + 1) % vals.length];
        }
    }

    // Shared settings for CPVP & Crystal Bot
    public static boolean nearestOnly = true;
    public static boolean players = true;
    public static boolean mobs = false;

    // CPVP Bot settings
    public static boolean autoWeb = true;
    public static boolean autoRunAndGap = true;

    // Crystal Bot settings
    public static boolean autoPearl = true;
    public static boolean autoObsidian = true;
    public static boolean autoAnchor = true;

    // Auto Mace Bot settings (Player Only / Mob Only)
    public static boolean macePlayersOnly = true;
    public static boolean maceMobsOnly = false;

    // Auto Totem settings (1ms, 1s, 2s)
    public static boolean autoTotem = true;
    public static TotemDelay totemDelay = TotemDelay.MS_1;

    private TargetSettings() {}
}
