package pl.afkzone;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.block.Action;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.World;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class AfkPlugin extends JavaPlugin implements Listener, TabExecutor {

    private final List<Rank> ranks = new ArrayList<>();
    private final Map<String, Location> spawns = new LinkedHashMap<>();
    private final Map<UUID, int[]> timers = new HashMap<>();
    private final Map<UUID, BossBar[]> bars = new HashMap<>();
    private final Random random = new Random();

    private File spawnsFile;
    private File zoneFile;
    private final Map<UUID, Location[]> selections = new HashMap<>();
    private World zoneWorld;
    private int[] zoneMin, zoneMax;
    private static final String WAND_NAME = "&6&lRóżdżka strefy AFK";
    private Economy economy;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadAll();

        getServer().getPluginManager().registerEvents(this, this);
        Objects.requireNonNull(getCommand("afk")).setExecutor(this);
        Objects.requireNonNull(getCommand("afkadmin")).setExecutor(this);

        // glowna petla - co sekunde
        Bukkit.getScheduler().runTaskTimer(this, this::tick, 20L, 20L);

        // bonus rang (np. FIRE + administracja) - poza strefa
        long keyTicks = getConfig().getLong("key-interval", 1800) * 20L;
        Bukkit.getScheduler().runTaskTimer(this, this::bonusTick, keyTicks, keyTicks);
    }

    @Override
    public void onDisable() {
        for (BossBar[] arr : bars.values()) {
            for (BossBar b : arr) if (b != null) b.removeAll();
        }
        bars.clear();
    }

    // ------------------------------------------------------------ load

    private void loadAll() {
        reloadConfig();
        loadRanks();
        loadSpawns();
        loadZone();
    }

    public List<Rank> getRanks() {
        return ranks;
    }

    private void loadRanks() {
        ranks.clear();
        ConfigurationSection sec = getConfig().getConfigurationSection("ranks");
        if (sec == null) return;
        for (String id : sec.getKeys(false)) {
            ConfigurationSection r = sec.getConfigurationSection(id);
            if (r == null) continue;
            Material icon = Material.matchMaterial(r.getString("icon", "LEATHER_BOOTS"));
            if (icon == null) icon = Material.LEATHER_BOOTS;
            ranks.add(new Rank(
                    id,
                    r.getString("name", id.toUpperCase()),
                    r.getString("color", "&f"),
                    r.getString("group", id),
                    r.getDouble("money", 0),
                    r.getDouble("chance", 0),
                    icon,
                    r.getBoolean("gui", false),
                    r.getBoolean("bonus", false)));
        }
    }

    private void loadSpawns() {
        spawns.clear();
        spawnsFile = new File(getDataFolder(), "spawns.yml");
        if (!spawnsFile.exists()) return;
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(spawnsFile);
        for (String key : cfg.getKeys(false)) {
            Location l = cfg.getLocation(key);
            if (l != null) spawns.put(key, l);
        }
    }

    private void loadZone() {
        zoneWorld = null;
        zoneMin = null;
        zoneMax = null;
        zoneFile = new File(getDataFolder(), "zone.yml");
        if (!zoneFile.exists()) return;
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(zoneFile);
        World w = Bukkit.getWorld(cfg.getString("world", ""));
        if (w == null) return;
        zoneWorld = w;
        zoneMin = new int[]{cfg.getInt("min.x"), cfg.getInt("min.y"), cfg.getInt("min.z")};
        zoneMax = new int[]{cfg.getInt("max.x"), cfg.getInt("max.y"), cfg.getInt("max.z")};
    }

    private void saveZone(Location a, Location b) {
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.set("world", a.getWorld().getName());
        cfg.set("min.x", Math.min(a.getBlockX(), b.getBlockX()));
        cfg.set("min.y", Math.min(a.getBlockY(), b.getBlockY()));
        cfg.set("min.z", Math.min(a.getBlockZ(), b.getBlockZ()));
        cfg.set("max.x", Math.max(a.getBlockX(), b.getBlockX()));
        cfg.set("max.y", Math.max(a.getBlockY(), b.getBlockY()));
        cfg.set("max.z", Math.max(a.getBlockZ(), b.getBlockZ()));
        try {
            getDataFolder().mkdirs();
            cfg.save(zoneFile);
        } catch (IOException ex) {
            getLogger().warning("Nie udalo sie zapisac zone.yml: " + ex.getMessage());
        }
        loadZone();
    }

    private void saveSpawns() {
        YamlConfiguration cfg = new YamlConfiguration();
        for (Map.Entry<String, Location> e : spawns.entrySet()) cfg.set(e.getKey(), e.getValue());
        try {
            getDataFolder().mkdirs();
            cfg.save(spawnsFile);
        } catch (IOException ex) {
            getLogger().warning("Nie udalo sie zapisac spawns.yml: " + ex.getMessage());
        }
    }

    // ------------------------------------------------------------ helpers

    private String prefix() {
        return Gui.c(getConfig().getString("prefix", "&c&lAFK &8▏ &7"));
    }

    private void msg(Player p, String key) {
        p.sendMessage(prefix() + Gui.c(getConfig().getString("messages." + key, key)));
    }

    /** Ranga gracza = najwyzsza ranga z listy, do ktorej grupy LuckPerms nalezy. */
    public Rank getRank(Player p) {
        for (int i = ranks.size() - 1; i >= 0; i--) {
            Rank r = ranks.get(i);
            if (r.group() != null && !r.group().isEmpty() && p.hasPermission("group." + r.group())) {
                return r;
            }
        }
        return ranks.isEmpty() ? null : ranks.get(0);
    }

    public boolean isInZone(Player p) {
        if (zoneWorld != null) {
            Location l = p.getLocation();
            if (!zoneWorld.equals(l.getWorld())) return false;
            int x = l.getBlockX(), y = l.getBlockY(), z = l.getBlockZ();
            return x >= zoneMin[0] && x <= zoneMax[0]
                    && y >= zoneMin[1] && y <= zoneMax[1]
                    && z >= zoneMin[2] && z <= zoneMax[2];
        }
        double radius = getConfig().getDouble("zone-radius", 100);
        double r2 = radius * radius;
        Location pl = p.getLocation();
        for (Location s : spawns.values()) {
            if (s.getWorld() == null || !s.getWorld().equals(pl.getWorld())) continue;
            if (pl.distanceSquared(s) <= r2) return true;
        }
        return false;
    }

    private Economy getEconomy() {
        if (economy == null) {
            RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
            if (rsp != null) economy = rsp.getProvider();
        }
        return economy;
    }

    private void giveMoney(Player p, double amount) {
        Economy eco = getEconomy();
        if (eco == null) {
            getLogger().warning("Brak Vault/ekonomii - nie mozna wyplacic nagrody!");
            return;
        }
        eco.depositPlayer(p, amount);
        p.sendMessage(prefix() + Gui.c(getConfig().getString("messages.reward-money", "")
                .replace("{amount}", String.format(Locale.US, "%.2f", amount))));
    }

    private void giveKey(Player p) {
        String cmd = getConfig().getString("key-command", "getcase give %player% afk 1")
                .replace("%player%", p.getName()).replace("{player}", p.getName());
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
        msg(p, "reward-key");
    }

    private void teleportToZone(Player p) {
        if (spawns.isEmpty()) {
            msg(p, "no-spawns");
            return;
        }
        List<Location> list = new ArrayList<>(spawns.values());
        Location l = list.get(random.nextInt(list.size()));
        p.teleport(l);
        msg(p, "teleported");
    }

    private static String formatTime(int seconds) {
        if (seconds < 0) seconds = 0;
        int m = seconds / 60;
        int s = seconds % 60;
        return m > 0 ? m + "m " + s + "s" : s + "s";
    }

    // ------------------------------------------------------------ tick

    private void tick() {
        int rewardInt = Math.max(1, getConfig().getInt("reward-interval", 300));
        int keyInt = Math.max(1, getConfig().getInt("key-interval", 1800));

        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();

            if (spawns.isEmpty() || !isInZone(p)) {
                removeBars(id);
                timers.remove(id);
                continue;
            }

            Rank rank = getRank(p);
            if (rank == null) continue;

            int[] t = timers.computeIfAbsent(id, k -> new int[2]);
            t[0]++;
            t[1]++;

            if (t[0] >= rewardInt) {
                t[0] = 0;
                giveMoney(p, rank.money());
            }
            if (t[1] >= keyInt) {
                t[1] = 0;
                if (random.nextDouble() * 100.0 < rank.chance()) giveKey(p);
            }

            updateBars(p, rank, t, rewardInt, keyInt);
        }
    }

    private void bonusTick() {
        double chance = getConfig().getDouble("bonus-chance", 10.0);
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (isInZone(p)) continue;
            Rank r = getRank(p);
            if (r != null && r.bonus() && random.nextDouble() * 100.0 < chance) {
                giveKey(p);
            }
        }
    }

    // ------------------------------------------------------------ bossbars

    private void updateBars(Player p, Rank rank, int[] t, int rewardInt, int keyInt) {
        BossBar[] arr = bars.computeIfAbsent(p.getUniqueId(), k -> new BossBar[2]);
        String[] keys = {"reward", "key"};
        int[] intervals = {rewardInt, keyInt};

        for (int i = 0; i < 2; i++) {
            String base = "bossbars." + keys[i];
            if (!getConfig().getBoolean(base + ".enabled", true)) {
                if (arr[i] != null) {
                    arr[i].removeAll();
                    arr[i] = null;
                }
                continue;
            }
            double progress = Math.min(1.0, Math.max(0.0, t[i] / (double) intervals[i]));
            String title = Gui.c(getConfig().getString(base + ".title", "")
                    .replace("{time}", formatTime(intervals[i] - t[i]))
                    .replace("{percent}", String.format(Locale.US, "%.1f", progress * 100.0))
                    .replace("{chance}", String.format(Locale.US, "%.1f", rank.chance())));

            if (arr[i] == null) {
                BarColor color = BarColor.WHITE;
                BarStyle style = BarStyle.SOLID;
                try {
                    color = BarColor.valueOf(getConfig().getString(base + ".color", "WHITE").toUpperCase());
                } catch (IllegalArgumentException ignored) {
                }
                try {
                    style = BarStyle.valueOf(getConfig().getString(base + ".style", "SOLID").toUpperCase());
                } catch (IllegalArgumentException ignored) {
                }
                arr[i] = Bukkit.createBossBar(title, color, style);
                arr[i].addPlayer(p);
            }
            arr[i].setTitle(title);
            arr[i].setProgress(progress);
        }
    }

    private void removeBars(UUID id) {
        BossBar[] arr = bars.remove(id);
        if (arr == null) return;
        for (BossBar b : arr) if (b != null) b.removeAll();
    }

    // ------------------------------------------------------------ events

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        removeBars(e.getPlayer().getUniqueId());
        timers.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof GuiHolder holder)) return;
        e.setCancelled(true);
        if (e.getClickedInventory() == null || e.getClickedInventory() != e.getView().getTopInventory()) return;
        if (!(e.getWhoClicked() instanceof Player p)) return;

        int slot = e.getRawSlot();
        if (holder.type == GuiHolder.Type.MAIN) {
            switch (slot) {
                case 13 -> {
                    p.closeInventory();
                    teleportToZone(p);
                }
                case 31 -> p.closeInventory();
                case 35 -> {
                    if (e.isLeftClick()) Gui.openInfo(p, this);
                }
                default -> {
                }
            }
        } else if (holder.type == GuiHolder.Type.INFO) {
            if (slot == 49) p.closeInventory();
        }
    }

    @EventHandler
    public void onWand(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getClickedBlock() == null) return;
        Player p = e.getPlayer();
        ItemStack it = e.getItem();
        if (it == null || it.getType() != Material.GOLDEN_AXE || !it.hasItemMeta()
                || !it.getItemMeta().hasDisplayName()
                || !it.getItemMeta().getDisplayName().equals("§r" + Gui.c(WAND_NAME))) return;
        if (!p.hasPermission("afkzone.admin")) return;
        e.setCancelled(true);
        Location[] sel = selections.computeIfAbsent(p.getUniqueId(), k -> new Location[2]);
        Location l = e.getClickedBlock().getLocation();
        if (e.getAction() == Action.LEFT_CLICK_BLOCK) {
            sel[0] = l;
            p.sendMessage(prefix() + Gui.c("&aPunkt 1: &f" + l.getBlockX() + ", " + l.getBlockY() + ", " + l.getBlockZ()));
        } else if (e.getAction() == Action.RIGHT_CLICK_BLOCK) {
            sel[1] = l;
            p.sendMessage(prefix() + Gui.c("&aPunkt 2: &f" + l.getBlockX() + ", " + l.getBlockY() + ", " + l.getBlockZ()));
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof GuiHolder) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        if (p.hasPermission("afkzone.bypass")) return;
        if (spawns.isEmpty() || !isInZone(p)) return;

        String cmd = e.getMessage().substring(1).split(" ")[0].toLowerCase(Locale.ROOT);
        int colon = cmd.indexOf(':');
        if (colon >= 0) cmd = cmd.substring(colon + 1);

        List<String> allowed = getConfig().getStringList("allowed-commands");
        for (String a : allowed) {
            if (a.equalsIgnoreCase(cmd)) return;
        }
        e.setCancelled(true);
        msg(p, "blocked-command");
    }

    // ------------------------------------------------------------ commands

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("afk")) {
            if (!(sender instanceof Player p)) {
                sender.sendMessage("Tylko dla graczy.");
                return true;
            }
            Gui.openMain(p);
            return true;
        }

        // /afkadmin
        if (!sender.hasPermission("afkzone.admin")) {
            sender.sendMessage(Gui.c("&cBrak uprawnień."));
            return true;
        }
        if (args.length == 0) {
            sendHelp(sender);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "setspawn" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("Tylko dla graczy.");
                    return true;
                }
                if (args.length < 2) {
                    sender.sendMessage(prefix() + "Użycie: /afkadmin setspawn <nazwa>");
                    return true;
                }
                spawns.put(args[1], p.getLocation());
                saveSpawns();
                sender.sendMessage(prefix() + Gui.c("&aUstawiono spawn strefy AFK: &f" + args[1]));
            }
            case "delspawn" -> {
                if (args.length < 2) {
                    sender.sendMessage(prefix() + "Użycie: /afkadmin delspawn <nazwa>");
                    return true;
                }
                if (spawns.remove(args[1]) != null) {
                    saveSpawns();
                    sender.sendMessage(prefix() + Gui.c("&aUsunięto spawn: &f" + args[1]));
                } else {
                    sender.sendMessage(prefix() + Gui.c("&cNie ma takiego spawnu."));
                }
            }
            case "list" -> {
                sender.sendMessage(prefix() + Gui.c("&fSpawny strefy AFK (&e" + spawns.size() + "&f): &e"
                        + String.join("&7, &e", spawns.keySet())));
            }
            case "tp" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("Tylko dla graczy.");
                    return true;
                }
                if (args.length < 2 || !spawns.containsKey(args[1])) {
                    sender.sendMessage(prefix() + Gui.c("&cPodaj istniejący spawn."));
                    return true;
                }
                p.teleport(spawns.get(args[1]));
            }
            case "wand" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("Tylko dla graczy.");
                    return true;
                }
                p.getInventory().addItem(Gui.item(Material.GOLDEN_AXE, WAND_NAME, List.of(
                        "&7LPM &8- &fpunkt 1", "&7PPM &8- &fpunkt 2")));
                sender.sendMessage(prefix() + Gui.c("&aOtrzymałeś różdżkę. Zaznacz 2 rogi, potem &f/afkadmin setzone&a."));
            }
            case "pos1", "pos2" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("Tylko dla graczy.");
                    return true;
                }
                Location[] sel = selections.computeIfAbsent(p.getUniqueId(), k -> new Location[2]);
                sel[args[0].equalsIgnoreCase("pos1") ? 0 : 1] = p.getLocation().getBlock().getLocation();
                sender.sendMessage(prefix() + Gui.c("&aUstawiono &f" + args[0].toLowerCase() + "&a na Twojej pozycji."));
            }
            case "setzone" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("Tylko dla graczy.");
                    return true;
                }
                Location[] sel = selections.get(p.getUniqueId());
                if (sel == null || sel[0] == null || sel[1] == null) {
                    sender.sendMessage(prefix() + Gui.c("&cNajpierw zaznacz 2 punkty (&f/afkadmin wand &club &f/afkadmin pos1, pos2&c)."));
                    return true;
                }
                if (!Objects.equals(sel[0].getWorld(), sel[1].getWorld())) {
                    sender.sendMessage(prefix() + Gui.c("&cPunkty muszą być w tym samym świecie."));
                    return true;
                }
                saveZone(sel[0], sel[1]);
                sender.sendMessage(prefix() + Gui.c("&aObszar strefy AFK został zapisany!"));
            }
            case "delzone" -> {
                if (zoneFile != null && zoneFile.exists()) zoneFile.delete();
                loadZone();
                sender.sendMessage(prefix() + Gui.c("&aUsunięto obszar strefy (wraca promień z configu)."));
            }
            case "reload" -> {
                loadAll();
                sender.sendMessage(prefix() + Gui.c("&aPrzeładowano konfigurację."));
            }
            default -> sendHelp(sender);
        }
        return true;
    }

    private void sendHelp(CommandSender s) {
        s.sendMessage(Gui.c("&c&lAFKZone &7- komendy admina:"));
        s.sendMessage(Gui.c("&e/afkadmin setspawn <nazwa> &7- dodaj spawn (możesz dodać wiele)"));
        s.sendMessage(Gui.c("&e/afkadmin delspawn <nazwa> &7- usuń spawn"));
        s.sendMessage(Gui.c("&e/afkadmin list &7- lista spawnów"));
        s.sendMessage(Gui.c("&e/afkadmin tp <nazwa> &7- teleport do spawnu"));
        s.sendMessage(Gui.c("&e/afkadmin wand &7- różdżka do zaznaczania obszaru (LPM/PPM)"));
        s.sendMessage(Gui.c("&e/afkadmin pos1 | pos2 &7- zaznacz punkt swoją pozycją"));
        s.sendMessage(Gui.c("&e/afkadmin setzone &7- zapisz zaznaczony obszar strefy"));
        s.sendMessage(Gui.c("&e/afkadmin delzone &7- usuń obszar strefy"));
        s.sendMessage(Gui.c("&e/afkadmin reload &7- przeładuj config"));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!command.getName().equalsIgnoreCase("afkadmin") || !sender.hasPermission("afkzone.admin")) {
            return Collections.emptyList();
        }
        if (args.length == 1) {
            return filter(List.of("setspawn", "delspawn", "list", "tp", "wand", "pos1", "pos2", "setzone", "delzone", "reload"), args[0]);
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("delspawn") || args[0].equalsIgnoreCase("tp"))) {
            return filter(new ArrayList<>(spawns.keySet()), args[1]);
        }
        return Collections.emptyList();
    }

    private static List<String> filter(List<String> in, String start) {
        List<String> out = new ArrayList<>();
        for (String s : in) if (s.toLowerCase(Locale.ROOT).startsWith(start.toLowerCase(Locale.ROOT))) out.add(s);
        return out;
    }
}
