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
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.block.Container;
import org.bukkit.block.TileState;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import io.papermc.paper.event.player.AsyncChatEvent;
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
            inv = Bukkit.createInventory(this, size, Component.text(title, NamedTextColor.DARK_RED, TextDecoration.BOLD));
        }
        public Inventory getInventory() { return inv; }
    }

    @Override public void onEnable() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), "shop.yml").exists()) saveResource("shop.yml", false);
        shop = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "shop.yml"));
        getServer().getScheduler().runTaskTimer(this, () -> Bukkit.getOnlinePlayers().forEach(p -> {
            UUID id = p.getUniqueId();
            long gain = shop.getLong("gems-per-10-minutes", 1) * (data.getLong("boost." + id) > System.currentTimeMillis() ? 4 : 1);
            data.set("gems." + id, data.getLong("gems." + id) + gain);
            save();
        }), 12000L, 12000L);
        file = new File(getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(file);
        var picked = data.getConfigurationSection("color");
        if (picked != null) picked.getKeys(false).forEach(k -> chat.put(UUID.fromString(k), picked.getInt(k)));
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, () -> Bukkit.getOnlinePlayers().forEach(p -> { removeExpired(p); sidebar(p); }), 20L, 20L);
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
        line(o, 8, "\u263B", p.getName(), p.getPing() + "ms", NamedTextColor.GRAY);
        line(o, 7, "$", "Money", money(bal(p.getUniqueId())), NamedTextColor.GREEN);
        line(o, 6, "\u2605", "Gems", money(data.getLong("gems." + p.getUniqueId())), PINK);
        line(o, 5, "\u2694", "Kills", "" + p.getStatistic(Statistic.PLAYER_KILLS), NamedTextColor.RED);
        line(o, 4, "\u2620", "Deaths", "" + p.getStatistic(Statistic.DEATHS), NamedTextColor.GOLD);
        line(o, 3, "\u231A", "Playtime", minutes / 60 + "h " + minutes % 60 + "m", NamedTextColor.YELLOW);
        line(o, 2, "\u263A", "Online", "" + Bukkit.getOnlinePlayers().size(), NamedTextColor.LIGHT_PURPLE);
        line(o, 1, "\u2691", "Server", "FluxMC", NamedTextColor.AQUA);
    }

    private void line(Objective o, int slot, String symbol, String name, String value, TextColor color) {
        Score score = o.getScore("line" + slot);
        score.setScore(slot);
        score.customName(bold(symbol + " ", color).append(bold(name + ": ", NamedTextColor.WHITE)).append(bold(value, color)));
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

    private static Component txt(String s, TextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    private ItemStack icon(Material m, String name, TextColor color, List<Component> lore) {
        ItemStack item = new ItemStack(m);
        item.editMeta(meta -> { meta.displayName(bold(name, color)); meta.lore(lore); });
        return item;
    }

    private List<Component> tooltip(String info, TextColor color, List<Component> extra, String action) {
        List<Component> lore = new ArrayList<>(List.of(txt("Description", NamedTextColor.GRAY), Component.empty(),
            bold("Information:", color), txt(info, NamedTextColor.WHITE), Component.empty()));
        lore.addAll(extra);
        if (!extra.isEmpty()) lore.add(Component.empty());
        lore.add(txt("\u25B7 ", NamedTextColor.YELLOW)
            .append(bold("CLICK", NamedTextColor.YELLOW).decorate(TextDecoration.UNDERLINED))
            .append(bold(" " + action, NamedTextColor.YELLOW)));
        return lore;
    }

    private static Component bold(String s, TextColor c) {
        return txt(s, c).decorate(TextDecoration.BOLD);
    }

    private static final TextColor[] COLORS = {TextColor.color(0xA8E64B), TextColor.color(0x7CFC3A),
        TextColor.color(0xFF4D6D), TextColor.color(0x3DF53D), TextColor.color(0xFF2E3F), TextColor.color(0xFFA03C)};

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
            menu.inv.setItem(10 + i, icon(ICONS[i], NAMES[i].toUpperCase(Locale.ROOT) + " SHOP",
                COLORS[i], tooltip("Open the " + NAMES[i] + " shop", COLORS[i], List.of(), "To Open!")));
        menu.inv.setItem(16, icon(Material.AMETHYST_SHARD, "GEM SHOP", PINK,
            tooltip("Spend gems on special items", PINK, List.of(), "To Open!")));
        p.openInventory(menu.inv);
    }

    private void openCategory(Player p, String category, int page) {
        List<Material> items = shop.getStringList("categories." + category).stream()
            .map(Material::matchMaterial).filter(Objects::nonNull).toList();
        Menu menu = new Menu(true, 45, "FluxMC | " + category);
        menu.category = category;
        TextColor color = COLORS[Arrays.asList(NAMES).indexOf(category)];
        menu.page = page;
        boolean wide = category.equals("Blocks") || category.equals("Redstone");
        int per = wide ? 36 : 21;
        for (int i = 0; i < per && page * per + i < items.size(); i++) {
            Material m = items.get(page * per + i);
            List<Component> lines = new ArrayList<>();
            lines.add(txt("\u25B7 Buy Price: $", NamedTextColor.WHITE).append(bold("" + buyPrice(m), NamedTextColor.GREEN)));
            lines.add(txt("\u25B7 Seller: FluxMC", NamedTextColor.YELLOW));
            int slot = wide ? i : 10 + (i / 7) * 9 + i % 7;
            menu.inv.setItem(slot, icon(m, pretty(m), color,
                tooltip("Click here to buy " + pretty(m), color, lines, "To Buy!")));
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

    private static final TextColor PINK = TextColor.color(0xFF2E88);
    private final Map<UUID, Integer> chat = new java.util.concurrent.ConcurrentHashMap<>();
    private boolean breaking;

    private static final Material[] DYES = {Material.WHITE_DYE, Material.GRAY_DYE, Material.RED_DYE, Material.ORANGE_DYE,
        Material.YELLOW_DYE, Material.LIME_DYE, Material.GREEN_DYE, Material.LIGHT_BLUE_DYE, Material.CYAN_DYE,
        Material.BLUE_DYE, Material.PINK_DYE, Material.PURPLE_DYE, Material.BLACK_DYE};
    private static final int[] HEX = {0xFFFFFF, 0x999999, 0xFF5555, 0xFFAA00, 0xFFFF55, 0x55FF55, 0x00AA00,
        0x77BBFF, 0x00BBBB, 0x5577FF, 0xFF99DD, 0xAA44EE, 0x444455};
    private static final int[] DYE_SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24};

    private static final String[] TOOL_IDS = {"drill", "sell", "tree", "mine", "boost"};
    private static final String[] TOOL_NAMES = {"FLUX DRILL", "FLUX SELL AXE", "FLUX TREE FELLER", "FLUX MINE POTION", "FLUX BOOSTER"};
    private static final String[] TOOL_INFO = {"Mines a 3x3x3 area", "Break a chest to sell it", "Fells whole trees",
        "Haste VIII and Speed IV, 30m", "4x gems for 24 hours"};
    private static final Material[] TOOL_ITEMS = {Material.NETHERITE_PICKAXE, Material.NETHERITE_AXE,
        Material.DIAMOND_AXE, Material.POTION, Material.POTION};
    private static final int[] TOOL_COST = {2500, 2500, 2500, 5000, 7500};
    private static final int[] TOOL_DAYS = {4, 4, 4, 2, 4};

    private void later(Runnable r) { getServer().getScheduler().runTask(this, r); }

    private Menu gemMenu(String name, int size, int back) {
        Menu menu = new Menu(true, size, "FluxMC | " + name);
        menu.category = name;
        menu.inv.setItem(back, icon(Material.YELLOW_STAINED_GLASS_PANE, "BACK", NamedTextColor.YELLOW,
            tooltip("Go back", NamedTextColor.YELLOW, List.of(), "To Return!")));
        return menu;
    }

    private void openGems(Player p) {
        Menu menu = gemMenu("Gem Shop", 27, 22);
        menu.inv.setItem(12, icon(Material.WRITABLE_BOOK, "CHAT COLOUR", PINK,
            tooltip("Unlock a colour for your chat", PINK, List.of(), "To Browse!")));
        menu.inv.setItem(14, icon(Material.NETHERITE_PICKAXE, "GEM TOOLS", PINK,
            tooltip("Powerful tools that expire", PINK, List.of(), "To Browse!")));
        p.openInventory(menu.inv);
    }

    private void openColors(Player p) {
        Menu menu = gemMenu("Chat Colour", 36, 31);
        List<Integer> owned = data.getIntegerList("owned." + p.getUniqueId());
        for (int i = 0; i < DYES.length; i++) {
            TextColor c = TextColor.color(HEX[i]);
            boolean has = owned.contains(i);
            menu.inv.setItem(DYE_SLOTS[i], icon(DYES[i], pretty(DYES[i]).replace(" Dye", ""), c,
                tooltip("Colour your chat messages", c, List.of(txt(has ? "Owned" : "Price: 500 Gems", PINK)),
                    has ? "To Use!" : "To Buy!")));
        }
        p.openInventory(menu.inv);
    }

    private void openTools(Player p) {
        Menu menu = gemMenu("Gem Tools", 27, 22);
        for (int i = 0; i < TOOL_IDS.length; i++)
            menu.inv.setItem(11 + i, icon(TOOL_ITEMS[i], TOOL_NAMES[i], PINK, tooltip(TOOL_INFO[i], PINK, List.of(
                txt("Expires after " + TOOL_DAYS[i] + " days", NamedTextColor.GRAY),
                txt("Price: " + money(TOOL_COST[i]) + " Gems", PINK)), "To Buy!")));
        p.openInventory(menu.inv);
    }

    private boolean takeGems(Player p, long cost) {
        String key = "gems." + p.getUniqueId();
        if (data.getLong(key) < cost) { p.sendMessage("Not enough gems."); return false; }
        data.set(key, data.getLong(key) - cost);
        save();
        return true;
    }

    private void clickColor(Player p, int slot) {
        if (slot == 31) { later(() -> openGems(p)); return; }
        for (int i = 0; i < DYE_SLOTS.length; i++) {
            if (DYE_SLOTS[i] != slot) continue;
            UUID id = p.getUniqueId();
            List<Integer> owned = new ArrayList<>(data.getIntegerList("owned." + id));
            if (!owned.contains(i)) {
                if (!takeGems(p, 500)) return;
                owned.add(i);
                data.set("owned." + id, owned);
            }
            data.set("color." + id, i);
            chat.put(id, i);
            save();
            p.sendMessage("Chat colour set.");
            later(() -> openColors(p));
        }
    }

    private void clickTool(Player p, int slot) {
        if (slot == 22) { later(() -> openGems(p)); return; }
        int i = slot - 11;
        if (i < 0 || i >= TOOL_IDS.length) return;
        if (p.getInventory().firstEmpty() < 0) { p.sendMessage("Inventory full."); return; }
        if (!takeGems(p, TOOL_COST[i])) return;
        ItemStack item = new ItemStack(TOOL_ITEMS[i]);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(bold(TOOL_NAMES[i], PINK));
        meta.lore(List.of(txt(TOOL_INFO[i], NamedTextColor.WHITE),
            txt("Expires " + TOOL_DAYS[i] + " days after purchase", NamedTextColor.GRAY)));
        meta.getPersistentDataContainer().set(new NamespacedKey(this, "tool"), PersistentDataType.STRING, TOOL_IDS[i]);
        meta.getPersistentDataContainer().set(new NamespacedKey(this, "expires"), PersistentDataType.LONG,
            System.currentTimeMillis() + TOOL_DAYS[i] * 86_400_000L);
        if (meta instanceof PotionMeta potion && i == 3) {
            potion.addCustomEffect(new PotionEffect(PotionEffectType.HASTE, 36000, 7), true);
            potion.addCustomEffect(new PotionEffect(PotionEffectType.SPEED, 36000, 3), true);
        }
        item.setItemMeta(meta);
        p.getInventory().addItem(item);
        p.sendMessage("Bought " + TOOL_NAMES[i]);
    }

    private String toolId(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return "";
        return item.getItemMeta().getPersistentDataContainer()
            .getOrDefault(new NamespacedKey(this, "tool"), PersistentDataType.STRING, "");
    }

    private void removeExpired(Player p) {
        ItemStack[] items = p.getInventory().getContents();
        for (int i = 0; i < items.length; i++) {
            if (toolId(items[i]).isEmpty()) continue;
            Long until = items[i].getItemMeta().getPersistentDataContainer()
                .get(new NamespacedKey(this, "expires"), PersistentDataType.LONG);
            if (until != null && until < System.currentTimeMillis()) p.getInventory().setItem(i, null);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (breaking) return;
        Player p = e.getPlayer();
        String id = toolId(p.getInventory().getItemInMainHand());
        Block start = e.getBlock();
        if (id.equals("sell") && start.getState(false) instanceof Container box) {
            Inventory inv = box instanceof Chest chest ? chest.getBlockInventory() : box.getInventory();
            long total = 0;
            for (int i = 0; i < inv.getSize(); i++) {
                ItemStack item = inv.getItem(i);
                if (item == null || sellPrice(item.getType()) <= 0 || !item.isSimilar(new ItemStack(item.getType()))) continue;
                total += sellPrice(item.getType()) * item.getAmount();
                inv.setItem(i, null);
            }
            if (total > 0) { setBal(p.getUniqueId(), bal(p.getUniqueId()) + total); p.sendMessage("Sold for $" + total); }
            return;
        }
        List<Block> extra = new ArrayList<>();
        if (id.equals("drill")) {
            for (int x = -1; x <= 1; x++)
                for (int y = -1; y <= 1; y++)
                    for (int z = -1; z <= 1; z++) extra.add(start.getRelative(x, y, z));
        } else if (id.equals("tree") && Tag.LOGS.isTagged(start.getType())) {
            Deque<Block> queue = new ArrayDeque<>(List.of(start));
            Set<Block> seen = new HashSet<>(queue);
            while (!queue.isEmpty() && seen.size() < 150) {
                Block b = queue.poll();
                for (int x = -1; x <= 1; x++)
                    for (int y = 0; y <= 1; y++)
                        for (int z = -1; z <= 1; z++) {
                            Block next = b.getRelative(x, y, z);
                            if (Tag.LOGS.isTagged(next.getType()) && seen.add(next)) { queue.add(next); extra.add(next); }
                        }
            }
        }
        // breakBlock fires its own event, so land protection plugins are still respected
        breaking = true;
        try {
            for (Block b : extra)
                if (!b.equals(start) && !b.getType().isAir() && !b.isLiquid() && b.getType().getHardness() >= 0
                        && !(b.getState() instanceof TileState)) p.breakBlock(b);
        } finally {
            breaking = false;
        }
    }

    @EventHandler public void onDrink(PlayerItemConsumeEvent e) {
        if (toolId(e.getItem()).equals("boost")) {
            data.set("boost." + e.getPlayer().getUniqueId(), System.currentTimeMillis() + 86_400_000L);
            save();
            e.getPlayer().sendMessage("4x gems for 24 hours!");
        }
    }

    @EventHandler public void onChat(AsyncChatEvent e) {
        Integer c = chat.get(e.getPlayer().getUniqueId());
        if (c != null) e.message(e.message().color(TextColor.color(HEX[c])));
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
            if (slot == 16) later(() -> openGems(p));
            for (int i = 0; i < NAMES.length; i++)
                if (type == ICONS[i]) { String c = NAMES[i]; getServer().getScheduler().runTask(this, () -> openCategory(p, c, 0)); }
            return;
        }
        if (m.category.equals("Gem Shop")) {
            if (slot == 12) later(() -> openColors(p));
            if (slot == 14) later(() -> openTools(p));
            if (slot == 22) later(() -> openMain(p));
            return;
        }
        if (m.category.equals("Chat Colour")) { clickColor(p, slot); return; }
        if (m.category.equals("Gem Tools")) { clickTool(p, slot); return; }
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
