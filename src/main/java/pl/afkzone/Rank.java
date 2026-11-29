package pl.afkzone;

import org.bukkit.Material;

public record Rank(String id, String name, String color, String group,
                   double money, double chance, Material icon,
                   boolean gui, boolean bonus) {
}
