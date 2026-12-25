package bot;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import java.util.*;

/** 透過 FightBot 公開的 API 使用它的機器人（用反射，編譯時不需要它的 jar） */
final class FightBotHook {
    private static Class<?> type(String name) throws ReflectiveOperationException {
        Plugin fb = Bukkit.getPluginManager().getPlugin("FightBot");
        return fb.getClass().getClassLoader().loadClass("com.example.fightbot." + name);
    }

    static boolean available() {
        Plugin fb = Bukkit.getPluginManager().getPlugin("FightBot");
        return fb != null && fb.isEnabled();
    }

    static boolean isBot(Player p) {
        if (!available()) return false;
        try { return (Boolean) type("FightBotAPI").getMethod("isBot", Player.class).invoke(null, p); }
        catch (ReflectiveOperationException e) { return false; }
    }

    static Object spawn(String name, Location at) throws ReflectiveOperationException {
        return type("FightBotAPI").getMethod("spawn", String.class, Location.class).invoke(null, name, at);
    }

    static Player player(Object bot) throws ReflectiveOperationException {
        return (Player) type("BotHandle").getMethod("getPlayer").invoke(bot);
    }

    /** 換上 kit、設定難度並開打。kit 格式同玩家背包（36-39 護甲、40 副手） */
    static void fight(Object bot, ItemStack[] kit, int difficulty, Player target) throws ReflectiveOperationException {
        Class<?> h = type("BotHandle");
        ItemStack[] pack = (ItemStack[]) h.getMethod("getPack").invoke(bot);
        h.getMethod("setPack", ItemStack[].class).invoke(bot, (Object) new ItemStack[pack.length]);
        var equip = h.getMethod("setEquipment", EquipmentSlot.class, ItemStack.class);
        EquipmentSlot[] armor = {EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD};
        for (int i = 0; i < 4; i++) equip.invoke(bot, armor[i], kit[36 + i]);
        equip.invoke(bot, EquipmentSlot.OFF_HAND, kit[40]);
        int main = -1;
        for (int i = 0; i < 36; i++) {
            if (kit[i] == null) continue;
            String n = kit[i].getType().name();
            if (n.endsWith("_SWORD") || (main < 0 && n.endsWith("_AXE"))) main = i;
        }
        equip.invoke(bot, EquipmentSlot.HAND, main < 0 ? null : kit[main]);
        List<ItemStack> rest = new ArrayList<>();
        for (int i = 0; i < 36; i++) if (kit[i] != null && i != main) rest.add(kit[i].clone());
        h.getMethod("give", ItemStack[].class).invoke(bot, (Object) rest.toArray(ItemStack[]::new));
        h.getMethod("setDifficulty", int.class).invoke(bot, difficulty);
        h.getMethod("fight", List.class).invoke(bot, List.of(target));
    }

    static void remove(Object bot) {
        try { type("BotHandle").getMethod("remove").invoke(bot); }
        catch (ReflectiveOperationException e) { Bukkit.getLogger().warning("移除 FightBot 機器人失敗: " + e); }
    }
}
