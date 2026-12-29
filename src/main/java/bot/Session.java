package bot;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.LivingEntity;
import java.util.*;

final class Session {
    enum Mode { FIGHT, DTAP, ANCHOR, SHIELD }
    final Mode mode;
    final UUID owner;
    final Location origin, botHome;
    LivingEntity bot;
    Object fightBot;        // FightBot 的 BotHandle；null = 內建機器人
    int level, totems, gapples, pops, tick, lastHit;
    long lastBlast;
    boolean attacking, started, ended;
    UUID botId;
    org.bukkit.inventory.ItemStack[] kit;
    // 以下只有 /qbot 的競技場對戰使用
    org.bukkit.util.BoundingBox box;
    boolean explode;
    Location lobby;
    Runnable release;
    final Map<Block, BlockData> changed = new LinkedHashMap<>();

    Session(Mode mode, UUID owner, Location origin, Location botHome) {
        this.mode = mode; this.owner = owner; this.origin = origin; this.botHome = botHome;
    }
}
