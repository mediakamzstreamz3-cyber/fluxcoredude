package me.mycore;

import java.io.File;
import java.io.IOException;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.meta.ItemMeta;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import org.bukkit.scoreboard.*;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.plugin.java.JavaPlugin;

public class MyCore extends JavaPlugin implements Listener {
    private File file;
    private YamlConfiguration data;

    private YamlConfiguration shop;

    private static class Menu implements InventoryHolder {
        final boolean shop;
        String category;
        int page;
        Inventory inv;
        Menu(boolean shop, int size, String title) {
            this.shop = shop;
            inv = Bukkit.createInventory(this, size, Component.text(title));
        }
        public Inventory getInventory() { return inv; }
    }

    @Override public void onEnable() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), "shop.yml").exists()) saveResource("shop.yml", false);
        shop = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "shop.yml"));
        getServer().getScheduler().runTaskTimer(this, () -> Bukkit.getOnlinePlayers()
            .forEach(p -> { String k = "gems." + p.getUniqueId(); data.set(k, data.getLong(k) + 1); save(); }), 12000L, 12000L);
        file = new File(getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(file);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, () -> Bukkit.getOnlinePlayers().forEach(this::sidebar), 20L, 20L);
    }

    @Override public void onDisable() {
        // close sell menus so nobody loses items on reload or restart
        for (Player p : Bukkit.getOnlinePlayers())
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Menu m) {
                if (!m.shop) sellAll(p, m.inv);
                p.closeInventory();
            }
    }

    private void sidebar(Player p) {
        Scoreboard board = p.getScoreboard();
        if (board == Bukkit.getScoreboardManager().getMainScoreboard()) {
            board = Bukkit.getScoreboardManager().getNewScoreboard();
            p.setScoreboard(board);
        }
        Objective o = board.getObjective("side");
        if (o == null) {
            o = board.registerNewObjective("side", Criteria.DUMMY,
                Component.text("FLUXMC", TextColor.color(0x55FFFF), TextDecoration.BOLD));
            o.setDisplaySlot(DisplaySlot.SIDEBAR);
            o.numberFormat(NumberFormat.blank());
        }
        long minutes = p.getStatistic(Statistic.PLAY_ONE_MINUTE) / 1200;
        line(o, 8, p.getName(), p.getPing() + "ms", NamedTextColor.GRAY);
        line(o, 7, "$ Money", money(bal(p.getUniqueId())), NamedTextColor.GREEN);
        line(o, 6, "\u2605 Gems", money(data.getLong("gems." + p.getUniqueId())), NamedTextColor.LIGHT_PURPLE);
        line(o, 5, "\u2694 Kills", "" + p.getStatistic(Statistic.PLAYER_KILLS), NamedTextColor.RED);
        line(o, 4, "\u2620 Deaths", "" + p.getStatistic(Statistic.DEATHS), NamedTextColor.GOLD);
        line(o, 3, "\u231A Playtime", minutes / 60 + "h " + minutes % 60 + "m", NamedTextColor.YELLOW);
        line(o, 2, "\u263A Online", "" + Bukkit.getOnlinePlayers().size(), NamedTextColor.AQUA);
        line(o, 1, "Server", "FluxMC", NamedTextColor.AQUA);
    }

    private void line(Objective o, int slot, String name, String value, NamedTextColor color) {
        Score score = o.getScore("line" + slot);
        score.setScore(slot);
        score.customName(Component.text(name + ": ", NamedTextColor.WHITE).append(Component.text(value, color)));
    }

    private void save() {
        try { data.save(file); } catch (IOException e) { getLogger().severe("Could not save data: " + e.getMessage()); }
    }

    private long bal(UUID id) { return data.getLong("money." + id, getConfig().getLong("starting-balance")); }

    private void setBal(UUID id, long amount) { data.set("money." + id, amount); save(); }

    private long buyPrice(Material m) { return shop.getLong("prices." + m.name()); }

    private long sellPrice(Material m) {
        return shop.getStringList("no-sell").contains(m.name()) ? 0 : buyPrice(m) / 10;
    }

    private static String money(long v) {
        if (v >= 1_000_000) return String.format(Locale.US, "%.1fM", v / 1_000_000.0);
        if (v >= 1_000) return String.format(Locale.US, "%.1fK", v / 1_000.0);
        return "" + v;
    }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) { sender.sendMessage("Players only."); return true; }
        UUID id = p.getUniqueId();
        switch (cmd.getName()) {
            case "bal" -> p.sendMessage("Balance: $" + bal(id));
            case "pay" -> {
                if (args.length != 2) return false;
                Player to = Bukkit.getPlayerExact(args[0]);
                long amount;
                try { amount = Long.parseLong(args[1]); } catch (NumberFormatException e) { return false; }
                if (to == null || to.equals(p)) p.sendMessage("Pick another online player.");
                else if (amount <= 0 || amount > bal(id)) p.sendMessage("You can't pay that amount.");
                else {
                    setBal(id, bal(id) - amount);
                    setBal(to.getUniqueId(), bal(to.getUniqueId()) + amount);
                    p.sendMessage("Paid " + to.getName() + " $" + amount);
                    to.sendMessage(p.getName() + " paid you $" + amount);
                }
            }
            case "baltop" -> {
                var money = data.getConfigurationSection("money");
                if (money == null) { p.sendMessage("No balances yet."); return true; }
                money.getKeys(false).stream()
                    .sorted(Comparator.comparingLong((String k) -> money.getLong(k)).reversed())
                    .limit(10)
                    .forEach(k -> p.sendMessage(Bukkit.getOfflinePlayer(UUID.fromString(k)).getName() + ": $" + money.getLong(k)));
            }
            case "shop" -> openMain(p);
            case "sell" -> p.openInventory(new Menu(false, 54, "Sell (close to confirm)").inv);
            case "sethome" -> { data.set("home." + id, p.getLocation()); save(); p.sendMessage("Home set."); }
            case "home" -> go(p, "home." + id, "Use /sethome first.");
            case "setspawn" -> { data.set("spawn", p.getLocation()); save(); p.sendMessage("Spawn set."); }
            case "spawn" -> go(p, "spawn", "Spawn isn't set yet.");
            default -> { return false; }
        }
        return true;
    }

    private void go(Player p, String path, String missing) {
        Location loc = data.getLocation(path);
        if (loc == null) p.sendMessage(missing); else p.teleport(loc);
    }

    private static Component txt(String s, NamedTextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    private ItemStack icon(Material m, String name, NamedTextColor color, List<Component> lore) {
        ItemStack item = new ItemStack(m);
        item.editMeta(meta -> { meta.displayName(txt(name, color)); meta.lore(lore); });
        return item;
    }

    private List<Component> tooltip(String info, NamedTextColor color, List<Component> extra, String action) {
        List<Component> lore = new ArrayList<>(List.of(txt("Description", NamedTextColor.GRAY), Component.empty(),
            txt("Information:", color), txt(info, NamedTextColor.WHITE), Component.empty()));
        lore.addAll(extra);
        if (!extra.isEmpty()) lore.add(Component.empty());
        lore.add(txt("\u25B7 CLICK " + action, NamedTextColor.YELLOW));
        return lore;
    }

    private static String pretty(Material m) {
        StringBuilder b = new StringBuilder();
        for (String w : m.name().split("_"))
            b.append(w.charAt(0)).append(w.substring(1).toLowerCase(Locale.ROOT)).append(' ');
        return b.toString().trim();
    }

    private static final String[] NAMES = {"Blocks", "Decoration", "Gear", "Farm", "Redstone", "Food"};
    private static final Material[] ICONS = {Material.MOSS_BLOCK, Material.CRAFTING_TABLE,
        Material.TOTEM_OF_UNDYING, Material.WHEAT, Material.TARGET, Material.GOLDEN_CARROT};

    private void openMain(Player p) {
        Menu menu = new Menu(true, 27, "FluxMC | Shop");
        for (int i = 0; i < NAMES.length; i++)
            menu.inv.setItem(10 + i + (i > 2 ? 1 : 0), icon(ICONS[i], NAMES[i].toUpperCase(Locale.ROOT) + " SHOP",
                NamedTextColor.GREEN, tooltip("Open the " + NAMES[i] + " shop", NamedTextColor.GREEN, List.of(), "To Open!")));
        p.openInventory(menu.inv);
    }

    private void openCategory(Player p, String category, int page) {
        List<Material> items = shop.getStringList("categories." + category).stream()
            .map(Material::matchMaterial).filter(Objects::nonNull).toList();
        Menu menu = new Menu(true, 45, "FluxMC | " + category);
        menu.category = category;
        menu.page = page;
        boolean wide = category.equals("Blocks") || category.equals("Redstone");
        int per = wide ? 36 : 21;
        for (int i = 0; i < per && page * per + i < items.size(); i++) {
            Material m = items.get(page * per + i);
            List<Component> lines = new ArrayList<>();
            lines.add(txt("\u25B7 Buy Price: $" + buyPrice(m), NamedTextColor.GREEN));
            lines.add(txt("\u25B7 Sell Price: $" + sellPrice(m), NamedTextColor.GOLD));
            lines.add(txt("\u25B7 Seller: FluxMC", NamedTextColor.YELLOW));
            int slot = wide ? i : 10 + (i / 7) * 9 + i % 7;
            menu.inv.setItem(slot, icon(m, pretty(m), NamedTextColor.LIGHT_PURPLE,
                tooltip("Click here to buy " + pretty(m), NamedTextColor.LIGHT_PURPLE, lines, "To Buy!")));
        }
        if (page > 0) menu.inv.setItem(39, icon(Material.RED_STAINED_GLASS_PANE, "BACK", NamedTextColor.RED,
            tooltip("Go to the previous page", NamedTextColor.RED, List.of(), "To Go!")));
        menu.inv.setItem(40, icon(Material.YELLOW_STAINED_GLASS_PANE, "MENU", NamedTextColor.YELLOW,
            tooltip("Return to the shop menu", NamedTextColor.YELLOW, List.of(), "To Return!")));
        if ((page + 1) * per < items.size()) menu.inv.setItem(41, icon(Material.LIME_STAINED_GLASS_PANE, "NEXT", NamedTextColor.GREEN,
            tooltip("Go to the next page", NamedTextColor.GREEN, List.of(), "To Go!")));
        p.openInventory(menu.inv);
    }

    private ItemStack product(Material m) {
        ItemStack item = new ItemStack(m);
        if (!shop.getStringList("no-sell").contains(m.name())) return item;
        ItemMeta meta = item.getItemMeta();
        List<Enchantment> list = new ArrayList<>(List.of(Enchantment.UNBREAKING, Enchantment.MENDING));
        String n = m.name();
        if (n.endsWith("_HELMET") || n.endsWith("_CHESTPLATE") || n.endsWith("_LEGGINGS") || n.endsWith("_BOOTS")) list.add(Enchantment.PROTECTION);
        if (n.endsWith("_HELMET")) list.addAll(List.of(Enchantment.RESPIRATION, Enchantment.AQUA_AFFINITY));
        if (n.endsWith("_BOOTS")) list.addAll(List.of(Enchantment.FEATHER_FALLING, Enchantment.DEPTH_STRIDER));
        if (n.endsWith("_SWORD")) list.addAll(List.of(Enchantment.SHARPNESS, Enchantment.LOOTING, Enchantment.SWEEPING_EDGE, Enchantment.FIRE_ASPECT));
        if (n.endsWith("_PICKAXE") || n.endsWith("_SHOVEL") || n.endsWith("_AXE")) list.addAll(List.of(Enchantment.EFFICIENCY, Enchantment.FORTUNE));
        if (n.equals("DIAMOND_AXE")) list.add(Enchantment.SHARPNESS);
        list.forEach(e -> meta.addEnchant(e, e.getMaxLevel(), true));
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu m) || !m.shop) return;
        e.setCancelled(true);
        if (e.getClickedInventory() != m.inv || e.getCurrentItem() == null || !e.isLeftClick()) return;
        Player p = (Player) e.getWhoClicked();
        int slot = e.getSlot();
        Material type = e.getCurrentItem().getType();
        // menus are reopened on the next tick, which is safer inside a click event
        if (m.category == null) {
            for (int i = 0; i < NAMES.length; i++)
                if (type == ICONS[i]) { String c = NAMES[i]; getServer().getScheduler().runTask(this, () -> openCategory(p, c, 0)); }
            return;
        }
        if (slot >= 36) {
            if (slot == 40) getServer().getScheduler().runTask(this, () -> openMain(p));
            else getServer().getScheduler().runTask(this, () -> openCategory(p, m.category, m.page + (slot == 41 ? 1 : -1)));
            return;
        }
        long cost = buyPrice(type);
        if (cost <= 0) return;
        if (bal(p.getUniqueId()) < cost) { p.sendMessage("Not enough money."); return; }
        if (!p.getInventory().addItem(product(type)).isEmpty()) { p.sendMessage("Inventory full."); return; }
        setBal(p.getUniqueId(), bal(p.getUniqueId()) - cost);
        p.sendMessage("Bought " + pretty(type) + " for $" + cost);
    }

    @EventHandler public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu m && m.shop) e.setCancelled(true);
    }

    @EventHandler public void onClose(InventoryCloseEvent e) {
        if (e.getInventory().getHolder() instanceof Menu m && !m.shop) sellAll((Player) e.getPlayer(), m.inv);
    }

    private void sellAll(Player p, Inventory inv) {
        long total = 0;
        for (ItemStack item : inv.getContents()) {
            if (item == null) continue;
            long each = sellPrice(item.getType());
            // only plain items sell, so named or enchanted gear is returned
            if (each > 0 && item.isSimilar(new ItemStack(item.getType()))) total += each * item.getAmount();
            else p.getInventory().addItem(item).values().forEach(left -> p.getWorld().dropItem(p.getLocation(), left));
        }
        inv.clear();
        total = Math.round(total * Math.max(1, Math.min(5, shop.getDouble("sell-multiplier", 1))));
        if (total > 0) { setBal(p.getUniqueId(), bal(p.getUniqueId()) + total); p.sendMessage("Sold for $" + total); }
    }
}
