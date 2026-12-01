package com.probot;

public class CombatMode {
    public enum Mode {
        OFF,
        CRYSTAL,
        SWORD,
        MACE
    }

    public static Mode CURRENT = Mode.OFF;

    public static boolean isEnabled() {
        return CURRENT != Mode.OFF;
    }

    public static boolean isCrystalMode() {
        return CURRENT == Mode.CRYSTAL;
    }

    public static boolean isSwordMode() {
        return CURRENT == Mode.SWORD;
    }

    public static boolean isMaceMode() {
        return CURRENT == Mode.MACE;
    }

    public static void toggleCrystal() {
        CURRENT = (CURRENT == Mode.CRYSTAL) ? Mode.OFF : Mode.CRYSTAL;
    }

    public static void toggleSword() {
        CURRENT = (CURRENT == Mode.SWORD) ? Mode.OFF : Mode.SWORD;
    }

    public static void toggleMace() {
        CURRENT = (CURRENT == Mode.MACE) ? Mode.OFF : Mode.MACE;
    }
}
