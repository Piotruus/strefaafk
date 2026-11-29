package pl.afkzone;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class Gui {

    private Gui() {}

    public static String c(String s) {
        return ChatColor.translateAlternateColorCodes('&', s);
    }

    public static ItemStack item(Material m, String name, List<String> lore) {
        ItemStack stack = new ItemStack(m);
        ItemMeta meta = stack.getItemMeta();
        meta.setDisplayName("§r" + c(name));
        if (lore != null && !lore.isEmpty()) {
            List<String> l = new ArrayList<>();
            for (String line : lore) l.add("§r" + c(line));
            meta.setLore(l);
        }
        stack.setItemMeta(meta);
        return stack;
    }

    private static ItemStack closeItem() {
        return item(Material.BARRIER, "&c&lZamknij!", null);
    }

    /** Menu glowne: 4 rzedy. Gwiazda (13), bariera (31), zloto (35). */
    public static void openMain(Player p) {
        GuiHolder holder = new GuiHolder(GuiHolder.Type.MAIN);
        Inventory inv = Bukkit.createInventory(holder, 36, "Strefa AFK");
        holder.setInventory(inv);

        inv.setItem(13, item(Material.NETHER_STAR, "&aPrzejdź do strefy AFK!", List.of(
                "&7» &fTa opcja przeniesie Ciebie na najmniej",
                "&7» &fobciążony &bserwer AFK&f, który jest",
                "&7» &fnajmniej eksploatowany. &f&lNagrody&f za obecność",
                "&7» &fw strefie znajdziesz &eszczegółowo &fwypisane",
                "&7» &fw opcji, która jest w &e&nprawym dolnym",
                "",
                "&7» &aKliknij, aby przejść na serwer!")));

        inv.setItem(31, closeItem());

        inv.setItem(35, item(Material.GOLD_INGOT, "&6Informacje o strefie AFK!", List.of(
                "&7» &fSprawdź informacje o strefie AFK!",
                "&7» &fTutaj znajdziesz informacje o tym,",
                "&7» &fjakie przedmioty możesz otrzymać,",
                "&7» &fzależnie od tego jaką rangę posiadasz.",
                "",
                "&7» &aKliknij lewym&f, aby przejść!")));

        p.openInventory(inv);
    }

    /** Menu informacji: 6 rzedow. Tabliczka (4), buty rang (21..), bariera (49). */
    public static void openInfo(Player p, AfkPlugin plugin) {
        GuiHolder holder = new GuiHolder(GuiHolder.Type.INFO);
        Inventory inv = Bukkit.createInventory(holder, 54, "Informacje o strefie AFK");
        holder.setInventory(inv);

        inv.setItem(4, item(Material.OAK_SIGN, "&6O co chodzi?", List.of(
                "",
                "&fStojąc w &astrefie afk &fmożesz",
                "&azarobić &fnic nie robiąc!",
                "",
                "&fNiżej &azobaczysz &fco możesz zyskać",
                "&fstojąc w strefie mając konkretną rangę!")));

        int slot = 21;
        int minutesReward = plugin.getConfig().getInt("reward-interval", 300) / 60;
        int minutesKey = plugin.getConfig().getInt("key-interval", 1800) / 60;
        double bonus = plugin.getConfig().getDouble("bonus-chance", 10.0);

        for (Rank r : plugin.getRanks()) {
            if (!r.gui() || slot > 25) continue;
            List<String> lore = new ArrayList<>();
            lore.add("");
            lore.add("&f» Podstawowy drop co " + minutesReward + "min:");
            lore.add("&a- " + String.format(Locale.US, "%.2f", r.money()) + "$");
            lore.add("");
            lore.add("&6» Możliwy drop co " + minutesKey + "min:");
            lore.add("&e&n- 1x klucz do skrzynki AFK");
            lore.add("");
            lore.add("&f» Szansa na otrzymanie klucza: &a&n" + String.format(Locale.US, "%.1f", r.chance()) + "%");
            if (r.bonus()) {
                lore.add("");
                lore.add("&a» Dodatkowy bonus rangi:");
                lore.add("&a- Co " + minutesKey + "min &a&n" + String.format(Locale.US, "%.1f", bonus) + "% &aszansy na klucz AFK,");
                lore.add("&a  nawet gdy nie jesteś w strefie!");
            }
            inv.setItem(slot++, item(r.icon(), "&fPrzywileje rangi " + r.color() + r.name(), lore));
        }

        inv.setItem(49, closeItem());
        p.openInventory(inv);
    }
}
