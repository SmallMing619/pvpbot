package bot;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import java.util.*;

final class BotListener implements Listener {
    private final BotPlugin pl;
    BotListener(BotPlugin pl) { this.pl = pl; }

    private Session of(Entity e) { return pl.sessions.get(e.getUniqueId()); }
    private Session ofBot(Entity e) {
        for (Session s : pl.sessions.values()) if (s.bot != null && s.bot.equals(e)) return s;
        return null;
    }

    // ---------- 傷害 ----------
    @EventHandler(ignoreCancelled = true) public void onHit(EntityDamageByEntityEvent e) {
        Entity victim = e.getEntity(), damager = e.getDamager();
        if (damager instanceof Projectile pr && pr.getShooter() instanceof Entity shooter) damager = shooter;
        Session bot = ofBot(damager);
        if (bot != null) {   // 機器人只用插件控制的攻擊
            if ((bot.fightBot == null && !bot.attacking) || !victim.getUniqueId().equals(bot.owner)) e.setCancelled(true);
            return;
        }
        if (!(damager instanceof Player a)) return;
        Session target = ofBot(victim);
        if (target != null && !target.owner.equals(a.getUniqueId())) e.setCancelled(true);
        else if (victim instanceof Player v && v != a && (of(v) != null || of(a) != null)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        Session dummy = ofBot(e.getEntity());
        if (dummy != null && dummy.mode != Session.Mode.FIGHT) { feedback(dummy, e); return; }
        if (!(e.getEntity() instanceof Player p)) return;
        Session s = of(p);
        if (s == null || e.getFinalDamage() < p.getHealth()) return;
        if (p.getInventory().getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING
                || p.getInventory().getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING) return;
        e.setCancelled(true);
        if (s.mode == Session.Mode.FIGHT) Bukkit.getScheduler().runTask(pl, () -> pl.stop(s, "§c你輸了"));
        else BotPlugin.heal(p);
    }

    private void feedback(Session s, EntityDamageEvent e) {
        Player p = Bukkit.getPlayer(s.owner);
        if (p == null || e.getFinalDamage() <= 0) return;
        String text = String.format("§7傷害 §f%.1f", e.getFinalDamage());
        EntityDamageEvent.DamageCause cause = e.getCause();
        if (cause == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION
                || cause == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION) {
            long now = System.currentTimeMillis(), gap = now - s.lastBlast;
            if (s.mode == Session.Mode.DTAP && gap < 1000) text += " §a§lD-TAP！§e間隔 " + gap + " ms";
            s.lastBlast = now;
        }
        p.sendActionBar(net.kyori.adventure.text.Component.text(text + "  §7圖騰 §6" + s.pops));
    }

    @EventHandler(ignoreCancelled = true) public void onTotem(EntityResurrectEvent e) {
        Session s = ofBot(e.getEntity());
        if (s == null) return;
        s.pops++;
        Player p = Bukkit.getPlayer(s.owner);
        if (p != null) p.sendMessage(BotPlugin.PREFIX + "§6爆圖騰！第 " + s.pops + " 個");
        if (s.fightBot != null) return;
        if (s.mode == Session.Mode.FIGHT) s.totems--;
        Bukkit.getScheduler().runTaskLater(pl, () -> {
            if (!s.bot.isValid()) return;
            if (s.mode != Session.Mode.FIGHT) { pl.equipDummy(s); BotPlugin.heal(s.bot); }
            else if (s.totems > 0) s.bot.getEquipment().setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
        }, 1);
    }

    @EventHandler public void onDeath(EntityDeathEvent e) {
        Session s = ofBot(e.getEntity());
        if (s != null) {
            e.getDrops().clear();
            e.setDroppedExp(0);
            Bukkit.getScheduler().runTask(pl, () -> pl.stop(s, "§a§l你贏了！"));
            return;
        }
        if (e instanceof PlayerDeathEvent d && of(d.getEntity()) != null) {
            d.setKeepInventory(true);
            d.setKeepLevel(true);
            d.getDrops().clear();
            d.setDroppedExp(0);
            pl.stop(of(d.getEntity()), "§c練習結束");
        }
    }

    @EventHandler public void onRespawn(PlayerRespawnEvent e) {
        Bukkit.getScheduler().runTask(pl, () -> pl.restore(e.getPlayer()));
    }
    @EventHandler public void onJoin(PlayerJoinEvent e) {
        Bukkit.getScheduler().runTask(pl, () -> pl.restore(e.getPlayer()));
    }
    @EventHandler public void onQuit(PlayerQuitEvent e) {
        Session s = of(e.getPlayer());
        if (s != null) pl.stop(s, null);
    }

    // ---------- 防止物品外流與破壞地形 ----------
    @EventHandler public void onDrop(PlayerDropItemEvent e) { if (of(e.getPlayer()) != null) e.setCancelled(true); }
    @EventHandler public void onOpen(InventoryOpenEvent e) { if (of(e.getPlayer()) != null) e.setCancelled(true); }
    @EventHandler public void onEntity(PlayerInteractEntityEvent e) {
        if (of(e.getPlayer()) != null && !(e.getRightClicked() instanceof EnderCrystal)) e.setCancelled(true);
    }
    @EventHandler public void onArmorStand(PlayerArmorStandManipulateEvent e) {
        if (of(e.getPlayer()) != null) e.setCancelled(true);
    }
    @EventHandler public void onUse(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (of(e.getPlayer()) == null || e.getAction() != Action.RIGHT_CLICK_BLOCK || b == null) return;
        if (b.getState() instanceof TileState || b.getType() == Material.COMPOSTER || b.getType() == Material.FLOWER_POT)
            e.setUseInteractedBlock(Event.Result.DENY);
    }
    @EventHandler public void onCommand(PlayerCommandPreprocessEvent e) {
        if (of(e.getPlayer()) == null) return;
        String cmd = e.getMessage().toLowerCase();
        if (cmd.equals("/bot stop") || cmd.equals("/qbot stop")) return;
        e.setCancelled(true);
        e.getPlayer().sendMessage(BotPlugin.PREFIX + "§c練習中只能用 /bot stop 或 /qbot stop");
    }
    @EventHandler(ignoreCancelled = true) public void onPlace(BlockPlaceEvent e) {
        Session s = of(e.getPlayer()) != null ? of(e.getPlayer()) : ofBot(e.getPlayer());
        if (s == null) return;
        BlockState old = e.getBlockReplacedState();
        s.changed.putIfAbsent(old.getBlock(), old.getBlockData());
    }
    @EventHandler(ignoreCancelled = true) public void onBreak(BlockBreakEvent e) {
        Session s = of(e.getPlayer());
        if (s == null) return;
        if (!s.changed.containsKey(e.getBlock())) e.setCancelled(true);
        else e.setDropItems(false);
    }
    @EventHandler(ignoreCancelled = true) public void onBucket(PlayerBucketEmptyEvent e) {
        if (of(e.getPlayer()) != null) { e.setCancelled(true); return; }
        Session bot = ofBot(e.getPlayer());   // 記下機器人倒的水，結束時還原
        if (bot != null) bot.changed.putIfAbsent(e.getBlock(), e.getBlock().getBlockData());
    }
    @EventHandler(ignoreCancelled = true) public void onFill(PlayerBucketFillEvent e) {
        if (of(e.getPlayer()) != null) e.setCancelled(true);
    }

    private void explode(Location at, List<Block> blocks) {
        for (Session s : pl.sessions.values()) {
            if (s.origin.getWorld() != at.getWorld() || s.origin.distance(at) > 40) continue;
            if (pl.getConfig().getBoolean("protect-terrain", true)) blocks.removeIf(b -> !s.changed.containsKey(b));
            else blocks.removeIf(b -> b.getState() instanceof TileState);
        }
    }
    @EventHandler public void onBoom(EntityExplodeEvent e) { explode(e.getLocation(), e.blockList()); }
    @EventHandler public void onBlockBoom(BlockExplodeEvent e) { explode(e.getBlock().getLocation(), e.blockList()); }

    // ---------- 選單 ----------
    @EventHandler public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }
    @EventHandler public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu m)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != m.inv) return;
        int slot = e.getSlot();
        if (m.type == Menu.Type.KITS) {
            if (slot < m.kits.size()) later(p, () -> pl.openLevel(p, m.kits.get(slot)));
        } else if (m.type == Menu.Type.LEVEL) {
            int picked = Arrays.binarySearch(BotPlugin.LEVEL_SLOTS, slot);
            if (slot == 31) { later(p, () -> pl.start(p, Session.Mode.FIGHT, m.kit, m.level)); return; }
            if (picked >= 0) m.level = picked;
            else if (slot == 29) m.level = Math.max(0, m.level - 1);
            else if (slot == 33) m.level = Math.min(9, m.level + 1);
            else return;
            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_PLING, 0.6f, 0.6f + m.level * 0.14f);
            pl.drawLevel(m);
        } else {
            Session.Mode mode = slot == 11 ? Session.Mode.DTAP : slot == 13 ? Session.Mode.ANCHOR
                    : slot == 15 ? Session.Mode.SHIELD : null;
            if (mode != null) later(p, () -> pl.start(p, mode, null, 0));
        }
    }
    private void later(Player p, Runnable action) {
        Bukkit.getScheduler().runTask(pl, () -> { p.closeInventory(); action.run(); });
    }
}
