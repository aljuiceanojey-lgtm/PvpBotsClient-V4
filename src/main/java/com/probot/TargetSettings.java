package com.probot;

public final class TargetSettings {
    public enum MaceMode {
        WIND_MACE_SPEAR("Wind + Mace Swap + Spear Lunge"),
        ELYTRA_MACE("Ely + Mace"),
        WEMMBU("Wemmbu Mode");

        private final String displayName;

        MaceMode(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }

        public MaceMode next() {
            MaceMode[] vals = values();
            return vals[(this.ordinal() + 1) % vals.length];
        }
    }

    public static boolean nearestOnly = true;
    public static boolean players = true;
    public static boolean mobs = false;

    public static boolean autoPearl = true;
    public static boolean autoObsidian = true;
    public static boolean autoAnchor = true;

    public static MaceMode maceMode = MaceMode.WIND_MACE_SPEAR;

    private TargetSettings() {}
}
