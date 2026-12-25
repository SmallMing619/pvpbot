package bot;

import org.bukkit.Bukkit;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import java.util.*;

final class Menu implements InventoryHolder {
    enum Type { KITS, LEVEL, PRACTICE }
    final Type type;
    final Inventory inv;
    final List<String> kits = new ArrayList<>();
    String kit;
    int level = 4;
    Menu(Type type, int size, String title) {
        this.type = type;
        inv = Bukkit.createInventory(this, size, title);
    }
    @Override public Inventory getInventory() { return inv; }
}
