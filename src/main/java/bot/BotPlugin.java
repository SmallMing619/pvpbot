package bot;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public final class BotPlugin extends JavaPlugin {
    static final String PREFIX = "§7[§9§lEmo §d§lServer§r§7]§r ";
    static final String[] LEVELS = {"LT5", "HT5", "LT4", "HT4", "LT3", "HT3", "LT2", "HT2", "LT1", "HT1"};
    static final int[] LEVEL_SLOTS = {11, 12, 13, 14, 15, 20, 21, 22, 23, 24};
    final Map<UUID, Session> sessions = new HashMap<>();

    @Override public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(new BotListener(this), this);
        Bukkit.getScheduler().runTaskTimer(this, this::tick, 1, 1);
    }
    @Override public void onDisable() {
        for (Session s : List.copyOf(sessions.values())) stop(s, null);
    }

    @Override public boolean onCommand(CommandSender sender, Command c, String label, String[] a) {
        if (!(sender instanceof Player p)) return true;
        Session s = sessions.get(p.getUniqueId());
        if (a.length > 0 && a[0].equalsIgnoreCase("stop")) {
            if (s != null) stop(s, "§e已結束");
            return true;
        }
        if (s != null) { p.sendMessage(PREFIX + "§c先用 /" + label + " stop 結束目前的練習"); return true; }
        if (!getConfig().getStringList("worlds").contains(p.getWorld().getName())) {
            p.sendMessage(PREFIX + "§c這個世界不能使用機器人");
            return true;
        }
        if (c.getName().equals("qbot")) openKits(p);
        else openPractice(p);
        return true;
    }

    @Override public List<String> onTabComplete(CommandSender s, Command c, String label, String[] a) {
        return a.length == 1 && "stop".startsWith(a[0].toLowerCase()) ? List.of("stop") : List.of();
    }

    // ---------- 選單 ----------
    static ItemStack item(Material type, String name, String... lore) {
        ItemStack it = new ItemStack(type);
        ItemMeta m = it.getItemMeta();
        m.setDisplayName(name);
        m.setLore(Arrays.asList(lore));
        m.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        it.setItemMeta(m);
        return it;
    }

    private void fill(Menu m) {
        for (int i = 0; i < m.inv.getSize(); i++) m.inv.setItem(i, item(Material.BLACK_STAINED_GLASS_PANE, " "));
    }

    private YamlConfiguration duel(String file) {
        return YamlConfiguration.loadConfiguration(new File(getDataFolder().getParentFile(), "PvPDuel/" + file));
    }

    private void openKits(Player p) {
        YamlConfiguration kits = duel("kits.yml");
        Set<String> names = new LinkedHashSet<>(duel("order.yml").getStringList("kits"));
        names.retainAll(kits.getKeys(false));
        names.addAll(kits.getKeys(false));
        if (names.isEmpty()) { p.sendMessage(PREFIX + "§c沒有 kit，請先用 PvPDuel 的 /duelkit create 建立"); return; }
        Menu m = new Menu(Menu.Type.KITS, 54, "§8選擇 Kit（打機器人）");
        for (String name : names) {
            if (m.kits.size() >= 54) break;
            ItemStack icon = kits.getItemStack(name + ".icon", new ItemStack(Material.IRON_SWORD)).clone();
            ItemMeta meta = icon.getItemMeta();
            meta.setDisplayName("§b§l" + name);
            meta.setLore(List.of("§e▶ 點擊選擇難度"));
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            icon.setItemMeta(meta);
            m.inv.setItem(m.kits.size(), icon);
            m.kits.add(name);
        }
        p.openInventory(m.inv);
    }

    void openLevel(Player p, String kit) {
        Menu m = new Menu(Menu.Type.LEVEL, 36, "§8難度 » " + kit);
        m.kit = kit;
        drawLevel(m);
        p.openInventory(m.inv);
    }

    /** 拉桿：選到的等級以下會亮起 */
    void drawLevel(Menu m) {
        fill(m);
        for (int i = 0; i < 10; i++) {
            Material color = i > m.level ? Material.GRAY_STAINED_GLASS_PANE
                    : i < 4 ? Material.LIME_STAINED_GLASS_PANE
                    : i < 7 ? Material.YELLOW_STAINED_GLASS_PANE : Material.RED_STAINED_GLASS_PANE;
            m.inv.setItem(LEVEL_SLOTS[i], item(i == m.level ? Material.NETHER_STAR : color,
                    (i == m.level ? "§6§l▶ " : "§f") + LEVELS[i]));
        }
        m.inv.setItem(29, item(Material.ARROW, "§c◀ 降低"));
        m.inv.setItem(33, item(Material.ARROW, "§a提高 ▶"));
        m.inv.setItem(31, item(Material.LIME_DYE, "§a§l開始（" + LEVELS[m.level] + "）"));
    }

    private void openPractice(Player p) {
        Menu m = new Menu(Menu.Type.PRACTICE, 27, "§8練習模式");
        fill(m);
        m.inv.setItem(11, item(Material.END_CRYSTAL, "§d§lD-Tap 練習", "§7假人持無限圖騰，顯示兩下爆炸的間隔"));
        m.inv.setItem(13, item(Material.RESPAWN_ANCHOR, "§5§l重生錨練習", "§7顯示每次傷害和爆圖騰次數"));
        m.inv.setItem(15, item(Material.SHIELD, "§b§l舉盾假人", "§7一直舉盾，另一手無限圖騰"));
        p.openInventory(m.inv);
    }

    // ---------- 開始 / 結束 ----------
    void start(Player p, Session.Mode mode, String kit, int level) {
        if (sessions.containsKey(p.getUniqueId())) return;
        if (mode == Session.Mode.FIGHT && !FightBotHook.available() && p.getWorld().getDifficulty() == Difficulty.PEACEFUL) {
            p.sendMessage(PREFIX + "§c和平難度無法生成戰鬥機器人"); return;
        }
        for (Session other : sessions.values())
            if (other.origin.getWorld() == p.getWorld() && other.origin.distance(p.getLocation()) < 40) {
                p.sendMessage(PREFIX + "§c附近有人在練習，請離遠一點"); return;
            }
        ItemStack[] kitItems = null;
        if (mode == Session.Mode.FIGHT) {
            kitItems = kitItems(p, kit);
            if (kitItems == null) { p.sendMessage(PREFIX + "§c讀不到這個 kit"); return; }
        }
        if (!snapshot(p)) return;
        Location home = p.getLocation().add(p.getLocation().getDirection().setY(0).normalize().multiply(5));
        Session s = new Session(mode, p.getUniqueId(), p.getLocation(), home);
        s.level = level;
        p.getInventory().clear();
        heal(p);
        p.setGameMode(GameMode.SURVIVAL);
        p.setFoodLevel(20);
        if (mode == Session.Mode.FIGHT) p.getInventory().setContents(kitItems);
        else givePractice(p, mode);
        sessions.put(s.owner, s);
        if (mode == Session.Mode.FIGHT && FightBotHook.available()) {
            if (!spawnFightBot(s, p, kitItems)) { stop(s, "§cFightBot 機器人生成失敗，請看後台訊息"); return; }
        } else if (mode == Session.Mode.FIGHT) spawnFighter(s, p, kitItems);
        else spawnDummy(s);
        p.sendMessage(PREFIX + "§a開始！用 /" + (mode == Session.Mode.FIGHT ? "qbot" : "bot") + " stop 結束");
    }

    void stop(Session s, String message) {
        if (!sessions.remove(s.owner, s)) return;
        if (s.fightBot != null) FightBotHook.remove(s.fightBot);
        else if (s.bot != null) s.bot.remove();
        s.changed.forEach((block, data) -> block.setBlockData(data, false));
        for (Entity e : s.origin.getWorld().getNearbyEntities(s.origin, 35, 35, 35))
            if (e instanceof EnderCrystal || e instanceof Item
                    || (e instanceof EnderPearl pearl && pearl.getShooter() instanceof Player o && o.getUniqueId().equals(s.owner)))
                e.remove();
        Player p = Bukkit.getPlayer(s.owner);
        if (p == null) return;
        restore(p);
        if (message != null) p.sendMessage(PREFIX + message);
    }

    /** 套用玩家在 PvPDuel 的排版 */
    private ItemStack[] kitItems(Player p, String kit) {
        List<?> list = duel("kits.yml").getList(kit + ".items");
        if (list == null) return null;
        ItemStack[] src = new ItemStack[41];
        for (int i = 0; i < Math.min(41, list.size()); i++)
            if (list.get(i) instanceof ItemStack it) src[i] = it;
        ItemStack[] out = src.clone();
        List<Integer> layout = duel("layouts.yml").getIntegerList(p.getUniqueId() + "." + kit);
        Set<Integer> valid = new HashSet<>();
        for (int i = 0; i < 36; i++) valid.add(i);
        valid.add(40);
        if (layout.size() == 37 && new HashSet<>(layout).equals(valid))
            for (int i = 0; i < 37; i++) out[i == 36 ? 40 : i] = src[layout.get(i)];
        return out;
    }

    static Map<Material, Integer> supplies(Session.Mode mode) {
        Map<Material, Integer> m = new LinkedHashMap<>();
        m.put(Material.NETHERITE_SWORD, 1);
        if (mode == Session.Mode.DTAP) { m.put(Material.END_CRYSTAL, 64); m.put(Material.OBSIDIAN, 64); }
        if (mode == Session.Mode.ANCHOR) { m.put(Material.RESPAWN_ANCHOR, 64); m.put(Material.GLOWSTONE, 64); }
        if (mode == Session.Mode.SHIELD) { m.put(Material.NETHERITE_AXE, 1); m.put(Material.BOW, 1); m.put(Material.ARROW, 64); }
        m.put(Material.GOLDEN_APPLE, 64);
        return m;
    }

    private void givePractice(Player p, Session.Mode mode) {
        PlayerInventory inv = p.getInventory();
        supplies(mode).forEach((type, n) -> inv.addItem(new ItemStack(type, n)));
        inv.setHelmet(new ItemStack(Material.NETHERITE_HELMET));
        inv.setChestplate(new ItemStack(Material.NETHERITE_CHESTPLATE));
        inv.setLeggings(new ItemStack(Material.NETHERITE_LEGGINGS));
        inv.setBoots(new ItemStack(Material.NETHERITE_BOOTS));
        inv.setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
    }

    private boolean spawnFightBot(Session s, Player p, ItemStack[] kit) {
        String name = "Bot_" + p.getName();
        if (name.length() > 16) name = name.substring(0, 16);
        try {
            s.fightBot = FightBotHook.spawn(name, s.botHome);
            if (s.fightBot == null) return false;
            s.bot = FightBotHook.player(s.fightBot);
        } catch (ReflectiveOperationException e) {
            getLogger().warning("FightBot: " + e);
            return false;
        }
        // LT5~HT4 = 1，LT3~LT2 = 2，HT2~HT1 = 3（FightBot 只有三級）
        int difficulty = s.level < 4 ? 1 : s.level < 7 ? 2 : 3;
        // 等機器人完全進入世界再給裝備
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (sessions.get(s.owner) != s || !p.isOnline()) return;
            try {
                s.bot = FightBotHook.player(s.fightBot);
                FightBotHook.fight(s.fightBot, kit, difficulty, p);
            } catch (ReflectiveOperationException e) {
                getLogger().warning("FightBot: " + e);
                stop(s, "§cFightBot 機器人啟動失敗");
            }
        }, 40);
        return true;
    }

    private void spawnDummy(Session s) {
        Mannequin m = s.botHome.getWorld().spawn(s.botHome, Mannequin.class);
        m.setPersistent(false);
        s.bot = m;
        equipDummy(s);
    }

    void equipDummy(Session s) {
        EntityEquipment eq = s.bot.getEquipment();
        eq.setHelmet(new ItemStack(Material.NETHERITE_HELMET));
        eq.setChestplate(new ItemStack(Material.NETHERITE_CHESTPLATE));
        eq.setLeggings(new ItemStack(Material.NETHERITE_LEGGINGS));
        eq.setBoots(new ItemStack(Material.NETHERITE_BOOTS));
        if (s.mode == Session.Mode.SHIELD) eq.setItemInMainHand(new ItemStack(Material.SHIELD));
        eq.setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
    }

    private void spawnFighter(Session s, Player p, ItemStack[] kit) {
        Husk h = s.botHome.getWorld().spawn(s.botHome, Husk.class, z -> {
            z.setAdult();
            z.setPersistent(false);
            z.setCanPickupItems(false);
            z.setCanBreakDoors(false);
        });
        s.bot = h;
        EntityEquipment eq = h.getEquipment();
        eq.clear();
        eq.setArmorContents(Arrays.copyOfRange(kit, 36, 40));
        ItemStack weapon = null;
        for (ItemStack it : kit) {
            if (it == null) continue;
            if (it.getType() == Material.TOTEM_OF_UNDYING) s.totems += it.getAmount();
            if (it.getType() == Material.GOLDEN_APPLE) s.gapples += it.getAmount();
            if (it.getType().name().endsWith("_SWORD") || (weapon == null && it.getType().name().endsWith("_AXE"))) weapon = it;
        }
        // 難度越高，可用的圖騰和金蘋果越多（不超過 kit 內的數量）
        s.totems = Math.min(s.totems, 1 + s.level / 2);
        s.gapples = Math.min(s.gapples, s.level);
        if (weapon != null) eq.setItemInMainHand(weapon.clone());
        if (s.totems > 0) eq.setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
        h.getAttribute(Attribute.MOVEMENT_SPEED).setBaseValue(0.24 + s.level * 0.013);
        h.getAttribute(Attribute.SPAWN_REINFORCEMENTS).setBaseValue(0);
        h.setTarget(p);
    }

    private double weaponDamage(ItemStack w) {
        String n = w.getType().name();
        double base = n.startsWith("NETHERITE") ? 8 : n.startsWith("DIAMOND") ? 7 : n.startsWith("IRON") ? 6 : 4;
        if (!n.endsWith("_SWORD") && !n.endsWith("_AXE")) return 2;
        if (n.endsWith("_AXE")) base += 2;
        int sharp = w.getEnchantmentLevel(Enchantment.SHARPNESS);
        return base + (sharp > 0 ? 0.5 * sharp + 0.5 : 0);
    }

    // ---------- 每 tick ----------
    private void tick() {
        for (Session s : List.copyOf(sessions.values())) {
            Player p = Bukkit.getPlayer(s.owner);
            if (p == null) { stop(s, null); continue; }
            if (p.getWorld() != s.origin.getWorld() || p.getLocation().distance(s.origin) > 30) {
                stop(s, "§c離開練習範圍，已結束"); continue;
            }
            s.tick++;
            boolean joining = s.fightBot != null && s.tick < 60;   // FightBot 機器人進場需要一點時間
            if (!joining && (s.bot == null || !s.bot.isValid())) { stop(s, "§c機器人消失了"); continue; }
            if (s.fightBot != null) continue;   // AI 由 FightBot 負責
            if (s.mode == Session.Mode.FIGHT) fight(s, p);
            else practice(s, p);
        }
    }

    private void fight(Session s, Player p) {
        Husk h = (Husk) s.bot;
        if (h.getTarget() != p) h.setTarget(p);
        ThreadLocalRandom random = ThreadLocalRandom.current();
        double distance = h.getLocation().distance(p.getLocation());
        double reach = 2.6 + s.level * 0.05;
        if (distance <= reach && h.hasLineOfSight(p) && s.tick - s.lastHit >= 18 - s.level) {
            s.lastHit = s.tick;
            double damage = weaponDamage(h.getEquipment().getItemInMainHand()) * (0.6 + s.level * 0.06);
            if (h.getVelocity().getY() < -0.1 && random.nextInt(10) < s.level) damage *= 1.5;   // 跳劈
            h.swingMainHand();
            s.attacking = true;
            p.damage(damage, h);
            s.attacking = false;
        }
        if (h.isOnGround() && distance < 5) {
            if (random.nextInt(100) < s.level) h.setVelocity(h.getVelocity().setY(0.42));
            else if (s.level >= 3 && random.nextInt(60) < s.level) {           // 左右走位
                Vector side = p.getLocation().toVector().subtract(h.getLocation().toVector()).setY(0);
                if (side.lengthSquared() > 0.01)
                    h.setVelocity(side.normalize().rotateAroundY(random.nextBoolean() ? 1.57 : -1.57).multiply(0.35).setY(0.1));
            }
        }
        if (s.gapples > 0 && h.getHealth() < 8 && !h.hasPotionEffect(PotionEffectType.REGENERATION)) {
            s.gapples--;
            h.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 100, 1));
            h.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 2400, 0));
            h.getWorld().playSound(h.getLocation(), Sound.ENTITY_PLAYER_BURP, 1, 1);
        }
    }

    private void practice(Session s, Player p) {
        if (s.mode == Session.Mode.SHIELD && !s.bot.hasActiveItem()) s.bot.startUsingItem(EquipmentSlot.HAND);
        if (s.tick % 20 == 0) {
            Vector look = p.getLocation().toVector().subtract(s.bot.getLocation().toVector());
            Location at = s.bot.getLocation().setDirection(look);
            if (at.distance(s.botHome) > 3) { at = s.botHome.clone().setDirection(look); s.bot.teleport(at); }
            else s.bot.setRotation(at.getYaw(), 0);
        }
        if (s.tick % 40 == 0) {   // 補充物資
            PlayerInventory inv = p.getInventory();
            supplies(s.mode).forEach((type, n) -> {
                int have = 0;
                for (ItemStack it : inv.getContents()) if (it != null && it.getType() == type) have += it.getAmount();
                if (have < n) inv.addItem(new ItemStack(type, n - have));
            });
            if (inv.getItemInOffHand().getType().isAir()) inv.setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
        }
    }

    // ---------- 背包備份 ----------
    static void heal(LivingEntity e) {
        e.setHealth(e.getAttribute(Attribute.MAX_HEALTH).getValue());
        e.setFireTicks(0);
    }

    private File snapFile(Player p) { return new File(getDataFolder(), "snapshots/" + p.getUniqueId() + ".yml"); }

    private boolean snapshot(Player p) {
        YamlConfiguration y = new YamlConfiguration();
        y.set("items", Arrays.asList(p.getInventory().getContents()));
        y.set("health", p.getHealth());
        y.set("food", p.getFoodLevel());
        y.set("mode", p.getGameMode().name());
        y.set("effects", new ArrayList<>(p.getActivePotionEffects()));
        try { y.save(snapFile(p)); }
        catch (IOException e) { p.sendMessage(PREFIX + "§c無法備份背包"); return false; }
        for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
        return true;
    }

    void restore(Player p) {
        File f = snapFile(p);
        if (!f.exists() || p.isDead()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        p.setItemOnCursor(null);
        if (p.getOpenInventory().getTopInventory().getType() == org.bukkit.event.inventory.InventoryType.CRAFTING)
            p.getOpenInventory().getTopInventory().clear();
        p.closeInventory();
        for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
        p.getInventory().setContents(y.getList("items", List.of()).stream()
                .map(o -> (ItemStack) o).toArray(ItemStack[]::new));
        p.setGameMode(GameMode.valueOf(y.getString("mode", "SURVIVAL")));
        for (Object o : y.getList("effects", List.of()))
            if (o instanceof PotionEffect e) p.addPotionEffect(e);
        p.setHealth(Math.max(1, Math.min(y.getDouble("health", 20), p.getAttribute(Attribute.MAX_HEALTH).getValue())));
        p.setFoodLevel(y.getInt("food", 20));
        p.setFireTicks(0);
        f.delete();
    }
}
