package dev.customcreations;

import org.bukkit.Material;

/** One custom model (sword, furniture, pet). */
public record Creation(String id, String name, Kind kind, Material base) {

    public enum Kind {
        WEAPON, FURNITURE, PET;

        public static Kind parse(String s) {
            return valueOf(s.trim().toUpperCase(java.util.Locale.ROOT));
        }
    }
}
