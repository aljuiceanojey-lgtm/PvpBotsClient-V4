package com.probot;

public final class CombatMode {
    public enum Mode {
        OFF,
        CRYSTAL,
        SWORD,
        MACE
    }

    private static Mode current = Mode.OFF;

    public static Mode get() {
        return current;
    }

    public static void toggleCrystal() {
        current = current == Mode.CRYSTAL ? Mode.OFF : Mode.CRYSTAL;
        if (current == Mode.OFF) {
            CombatBot.stopMoving();
        }
    }

    public static void toggleSword() {
        current = current == Mode.SWORD ? Mode.OFF : Mode.SWORD;
        if (current == Mode.OFF) {
            CombatBot.stopMoving();
        }
    }

    public static void toggleMace() {
        current = current == Mode.MACE ? Mode.OFF : Mode.MACE;
        if (current == Mode.OFF) {
            CombatBot.stopMoving();
        }
    }

    private CombatMode() {}
}
