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
import org.bukkit.util.BoundingBox;
import java.util.concurrent.ThreadLocalRandom;

public final class BotPlugin extends JavaPlugin {
    static final String PREFIX = "§7[§9§lEmo §d§lServer§r§7]§r ";
    static final String[] LEVELS = {"簡單", "普通", "困難"};
    /** 三格對應的內部強度（FightBot 難度 1、2、3） */
    static final int[] STRENGTH = {2, 5, 9};
    static final int[] LEVEL_SLOTS = {11, 13, 15};
    final Map<UUID, Session> sessions = new HashMap<>();
    final Set<String> botNames = new HashSet<>();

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
        String key = c.getName().equals("qbot") ? "qbot-worlds" : "practice-worlds";
        World w = p.getWorld();   // 不分大小寫，世界名稱或 key 都可以
        boolean listed = getConfig().getStringList(key).stream().anyMatch(n -> n.equals("*")
                || n.equalsIgnoreCase(w.getName()) || n.equalsIgnoreCase(w.getKey().getKey())
                || n.equalsIgnoreCase(w.getKey().toString()));
        if (!listed) {
            p.sendMessage(PREFIX + "§c這個世界不能使用 /" + c.getName());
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

    static final int[] KIT_SLOTS = new int[28];
    static { for (int i = 0; i < 28; i++) KIT_SLOTS[i] = 10 + i / 7 * 9 + i % 7; }

    private void border(Menu m, Material color) {
        int size = m.inv.getSize();
        for (int i = 0; i < size; i++)
            if (i < 9 || i >= size - 9 || i % 9 == 0 || i % 9 == 8) m.inv.setItem(i, item(color, " "));
    }

    private void openKits(Player p) {
        YamlConfiguration kits = duel("kits.yml");
        Set<String> names = new LinkedHashSet<>(duel("order.yml").getStringList("kits"));
        names.retainAll(kits.getKeys(false));
        names.addAll(kits.getKeys(false));
        if (names.isEmpty()) { p.sendMessage(PREFIX + "§c沒有 kit，請先用 PvPDuel 的 /duelkit create 建立"); return; }
        Menu m = new Menu(Menu.Type.KITS, 54, "§8⚔ 打機器人 » 選擇 Kit");
        border(m, Material.BLUE_STAINED_GLASS_PANE);
        m.inv.setItem(4, item(Material.NETHER_STAR, "§9§l機器人對戰", "§7選一個 Kit，再選難度"));
        for (String name : names) {
            if (m.kits.size() >= 28) break;
            ItemStack icon = kits.getItemStack(name + ".icon", new ItemStack(Material.IRON_SWORD)).clone();
            ItemMeta meta = icon.getItemMeta();
            meta.setDisplayName("§b§l" + name);
            meta.setLore(List.of("§8" + "─".repeat(14), "§7對手：§f機器人", "", "§e▶ 點擊選擇難度"));
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            icon.setItemMeta(meta);
            m.inv.setItem(KIT_SLOTS[m.kits.size()], icon);
            m.kits.add(name);
        }
        m.inv.setItem(49, item(Material.BARRIER, "§c關閉"));
        p.openInventory(m.inv);
    }

    void openLevel(Player p, String kit) {
        Menu m = new Menu(Menu.Type.LEVEL, 36, "§8⚔ 難度 » " + kit);
        m.kit = kit;
        drawLevel(m);
        p.openInventory(m.inv);
    }

    /** 三格難度，點哪格選哪格 */
    void drawLevel(Menu m) {
        m.inv.clear();
        border(m, Material.BLUE_STAINED_GLASS_PANE);
        Material[] colors = {Material.LIME_CONCRETE, Material.YELLOW_CONCRETE, Material.RED_CONCRETE};
        String[] codes = {"§a", "§e", "§c"};
        for (int i = 0; i < 3; i++) {
            ItemStack it = item(colors[i], codes[i] + "§l" + LEVELS[i], i == m.level ? "§6▶ 已選擇" : "§7點擊選擇");
            if (i == m.level) {
                ItemMeta meta = it.getItemMeta();
                meta.setEnchantmentGlintOverride(true);
                it.setItemMeta(meta);
            }
            m.inv.setItem(LEVEL_SLOTS[i], it);
        }
        m.inv.setItem(4, item(Material.DIAMOND_SWORD, "§b§l" + m.kit, "§7難度：" + codes[m.level] + LEVELS[m.level]));
        m.inv.setItem(27, item(Material.OAK_DOOR, "§7返回"));
        m.inv.setItem(31, item(Material.NETHER_STAR, "§a§l✔ 開始對戰", "§7難度 " + LEVELS[m.level]));
    }

    void reopenKits(Player p) { openKits(p); }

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
        if (mode != Session.Mode.FIGHT) for (Session other : sessions.values())
            if (other.origin.getWorld() == p.getWorld() && other.origin.distance(p.getLocation()) < 40) {
                p.sendMessage(PREFIX + "§c附近有人在練習，請離遠一點"); return;
            }
        ItemStack[] kitItems = null;
        if (mode == Session.Mode.FIGHT) {
            kitItems = kitItems(p, kit);
            if (kitItems == null) { p.sendMessage(PREFIX + "§c讀不到這個 kit"); return; }
        }
        Map<?, ?> arena = null;
        if (mode == Session.Mode.FIGHT) {
            arena = lease(p, kit);
            if (arena == null) { p.sendMessage(PREFIX + "§c沒有空的競技場（PvPDuel 要是 2.3 版以上）"); return; }
        }
        if (mode == Session.Mode.FIGHT && !snapshot(p)) {
            if (arena != null) ((Runnable) arena.get("release")).run();
            return;
        }
        Location origin = arena != null ? (Location) arena.get("pos1") : p.getLocation();
        Location home = arena != null ? (Location) arena.get("pos2")
                : p.getLocation().add(p.getLocation().getDirection().setY(0).normalize().multiply(5));
        Session s = new Session(mode, p.getUniqueId(), origin, home);
        s.level = level;
        s.started = arena == null;
        if (arena != null) {
            s.box = (BoundingBox) arena.get("box");
            s.explode = (Boolean) arena.get("explode");
            s.lobby = (Location) arena.get("lobby");
            s.release = (Runnable) arena.get("release");
            p.leaveVehicle();
            p.teleport(origin);
        }
        if (mode == Session.Mode.FIGHT) {   // /bot 練習用玩家自己的裝備
            p.getInventory().clear();
            heal(p);
            p.setGameMode(GameMode.SURVIVAL);
            p.setFoodLevel(20);
            p.getInventory().setContents(kitItems);
        }
        sessions.put(s.owner, s);
        if (mode == Session.Mode.FIGHT && FightBotHook.available()) {
            if (!spawnFightBot(s, p, kitItems)) { stop(s, "§cFightBot 機器人生成失敗，請看後台訊息"); return; }
        } else if (mode == Session.Mode.FIGHT) {
            spawnFighter(s, p, kitItems);
            s.bot.setAI(false);
        }
        else spawnDummy(s);
        if (mode == Session.Mode.FIGHT) countdown(s, 3);
        p.sendMessage(PREFIX + "§a開始！用 /" + (mode == Session.Mode.FIGHT ? "qbot" : "bot") + " stop 結束");
    }

    private Map<?, ?> lease(Player p, String kit) {
        var duel = Bukkit.getPluginManager().getPlugin("PvPDuel");
        if (duel == null || !duel.isEnabled()) return null;
        try {
            return (Map<?, ?>) duel.getClass().getMethod("leaseArena", UUID.class, String.class)
                    .invoke(duel, p.getUniqueId(), kit);
        } catch (ReflectiveOperationException e) {
            getLogger().warning("借用競技場失敗: " + e);
            return null;
        }
    }

    private void countdown(Session s, int n) {
        Player p = Bukkit.getPlayer(s.owner);
        if (p == null || sessions.get(s.owner) != s || s.ended) return;
        p.sendTitle(n > 0 ? "§e§l" + n : "§a§l開始！", "", 0, 20, 5);
        p.playSound(p, Sound.BLOCK_NOTE_BLOCK_PLING, 1, n > 0 ? 1 : 2);
        if (n > 0) { Bukkit.getScheduler().runTaskLater(this, () -> countdown(s, n - 1), 20); return; }
        s.started = true;
        if (s.fightBot == null) { s.bot.setAI(true); return; }
        // 簡單 = 1，普通 = 2，困難 = 3（FightBot 只有三級）
        int difficulty = s.level < 4 ? 1 : s.level < 7 ? 2 : 3;
        try {
            s.bot = FightBotHook.player(s.fightBot);
            if (s.bot != null) s.botId = s.bot.getUniqueId();
            FightBotHook.fight(s.fightBot, s.kit, difficulty, p);
            if (s.bot != null) {
                s.bot.teleport(s.botHome);
                s.bot.setInvisible(false);
                if (s.bot instanceof Player bot) {
                    if (bot.getGameMode() == GameMode.SPECTATOR) bot.setGameMode(GameMode.SURVIVAL);
                    p.showPlayer(this, bot);
                }
                UUID botId = s.bot.getUniqueId();
                Bukkit.getScheduler().runTaskLater(this, () -> diagnose(s, botId), 20);
            }
        } catch (ReflectiveOperationException e) {
            getLogger().warning("FightBot: " + e);
            stop(s, "§cFightBot 機器人啟動失敗");
        }
    }

    /** 看不到機器人時用：把它的狀態寫到後台 */
    private void diagnose(Session s, UUID id) {
        Player p = Bukkit.getPlayer(s.owner), bot = Bukkit.getPlayer(id);
        if (p == null || sessions.get(s.owner) != s) return;
        if (bot == null) { getLogger().info("[機器人診斷] 找不到機器人實體"); return; }
        Location l = bot.getLocation();
        getLogger().info(String.format("[機器人診斷] 世界=%s 位置=%.1f,%.1f,%.1f 模式=%s 隱形=%s 玩家看得到=%s 距離=%.1f",
                l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), bot.getGameMode(), bot.isInvisible(),
                p.canSee(bot), l.getWorld() == p.getWorld() ? l.distance(p.getLocation()) : -1.0));
    }

    private void voidDamage(Session s, LivingEntity e) {
        if (e.getWorld() == s.origin.getWorld() && e.getLocation().getY() < s.box.getMinY())
            e.damage(4, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.OUT_OF_WORLD).build());
    }

    /** 先在場地顯示勝負，3 秒後才傳回去 */
    void finish(Session s, boolean win) {
        if (s.ended) return;
        s.ended = true;
        // 輸了就馬上移除 FightBot 機器人，避免它繼續打
        if (!win && s.fightBot != null) {
            FightBotHook.remove(s.fightBot);
            s.fightBot = null;
            s.bot = null;
        }
        Player p = Bukkit.getPlayer(s.owner);
        if (p != null && s.box != null && p.getLocation().getY() < s.box.getMinY()) {
            p.setFallDistance(0);
            p.teleport(s.origin);
        }
        if (p != null) p.sendTitle(win ? "§6§l勝利" : "§c§l落敗", "§73 秒後傳回 spawn", 5, 50, 5);
        Bukkit.getScheduler().runTaskLater(this, () -> stop(s, win ? "§a§l你贏了！" : "§c你輸了"), 60);
    }

    void stop(Session s, String message) {
        if (!sessions.remove(s.owner, s)) return;
        if (s.fightBot != null) FightBotHook.remove(s.fightBot);
        else if (s.bot != null) s.bot.remove();
        s.changed.forEach((block, data) -> block.setBlockData(data, false));
        Collection<Entity> near = s.box != null ? s.origin.getWorld().getNearbyEntities(s.box)
                : s.origin.getWorld().getNearbyEntities(s.origin, 35, 35, 35);
        for (Entity e : s.mode == Session.Mode.FIGHT ? near : List.<Entity>of())
            if (e instanceof EnderCrystal || e instanceof Item
                    || (e instanceof EnderPearl pearl && pearl.getShooter() instanceof Player o && o.getUniqueId().equals(s.owner)))
                e.remove();
        if (s.release != null) s.release.run();
        if (s.botId != null && isEnabled()) {
            UUID id = s.botId;
            Bukkit.getScheduler().runTaskLater(this, () -> purge(id), 100);
        }
        Player p = Bukkit.getPlayer(s.owner);
        if (p == null) return;
        if (s.mode == Session.Mode.FIGHT) restore(p);
        if (s.lobby != null) {
            p.setWorldBorder(null);
            if (!p.isDead()) p.teleport(s.lobby);
        }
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

    private boolean spawnFightBot(Session s, Player p, ItemStack[] kit) {
        String name = "Bot_" + p.getName();
        if (name.length() > 16) name = name.substring(0, 16);
        try {
            botNames.add(name);   // 要在生成前記下，才擋得到加入訊息
            s.fightBot = FightBotHook.spawn(name, s.botHome);
            if (s.fightBot == null) return false;
            s.bot = FightBotHook.player(s.fightBot);
            if (s.bot != null) s.botId = s.bot.getUniqueId();
            s.kit = kit;   // 倒數結束時才給裝備開打
        } catch (ReflectiveOperationException e) {
            getLogger().warning("FightBot: " + e);
            return false;
        }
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
            if (s.ended) continue;
            Player p = Bukkit.getPlayer(s.owner);
            if (p == null) { stop(s, null); continue; }
            if (s.box != null) {
                // 掉出場地底部：讓他掉，用虛空傷害打死
                if (s.started && s.tick % 10 == 0) {
                    voidDamage(s, p);
                    if (s.bot != null && s.bot.isValid()) voidDamage(s, s.bot);
                }
                if (s.ended) continue;
                boolean falling = s.started && p.getLocation().getY() < s.box.getMinY();
                boolean botFalling = s.bot != null && s.bot.isValid() && s.bot.getLocation().getY() < s.box.getMinY();
                if (p.getWorld() != s.origin.getWorld() || (!falling && !s.box.contains(p.getLocation().toVector())))
                    p.teleport(s.origin);
                // 世界也要比對：其他插件可能在進服時把機器人傳走
                if (s.bot != null && s.bot.isValid() && (s.bot.getWorld() != s.origin.getWorld()
                        || (!(s.started && botFalling) && !s.box.contains(s.bot.getLocation().toVector())))) {
                    getLogger().info("[機器人診斷] 機器人跑到 " + s.bot.getWorld().getName() + "，拉回競技場");
                    s.bot.teleport(s.botHome);
                }
            } else if (p.getWorld() != s.origin.getWorld() || p.getLocation().distance(s.origin) > 30) {
                stop(s, "§c離開練習範圍，已結束"); continue;
            }
            s.tick++;
            boolean joining = s.fightBot != null && s.tick < 60;   // FightBot 機器人進場需要一點時間
            if (!joining && (s.bot == null || !s.bot.isValid())) { stop(s, "§c機器人消失了"); continue; }
            if (s.fightBot != null || !s.started) continue;   // AI 由 FightBot 負責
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

    /** 刪掉 FightBot 機器人留下的玩家資料（檔名就是它的 UUID） */
    private void purge(UUID id) {
        if (Bukkit.getPlayer(id) != null) return;
        Set<String> names = Set.of(id + ".dat", id + ".dat_old", id + ".json");
        try (var files = java.nio.file.Files.walk(Bukkit.getWorlds().get(0).getWorldFolder().toPath(), 4)) {
            files.filter(f -> names.contains(f.getFileName().toString())).forEach(f -> f.toFile().delete());
        } catch (IOException | java.io.UncheckedIOException e) {
            getLogger().warning("清除機器人資料失敗: " + e);
        }
        new File(getDataFolder().getParentFile(), "Essentials/userdata/" + id + ".yml").delete();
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
