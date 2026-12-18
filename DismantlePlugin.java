package dev.dismantle;

import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.ChatColor;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * DISMANTLE - inspired by Sukuna's slash.
 * /dismantle        -> gives you the Dismantle item (right-click to cast)
 * /dismantle cast   -> casts without the item
 * Works on Spigot and Paper 1.21+.
 */
public final class DismantlePlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    // ---- Tunables -------------------------------------------------------
    static final double RANGE = 16.0;
    static final double DAMAGE = 14.0;            // 7 hearts of TRUE damage (ignores armor + Protection)
    static final int MAX_TARGETS = 5;
    static final long COOLDOWN_MS = 15_000L;
    static final int ENERGY_COST = 20;
    static final double HIT_PADDING = 0.25;
    static final Material ITEM_MATERIAL = Material.NETHERITE_SWORD;

    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private Energy energy;
    private NamespacedKey itemKey;

    @Override
    public void onEnable() {
        itemKey = new NamespacedKey(this, "dismantle_item");
        // Replace with your own energy system if you have one.
        energy = new SimpleEnergy(this, 100, 1);
        getServer().getPluginManager().registerEvents(this, this);
        if (getCommand("dismantle") != null) {
            getCommand("dismantle").setExecutor(this);
            getCommand("dismantle").setTabCompleter(this);
        } else {
            getLogger().severe("Command 'dismantle' missing from plugin.yml!");
        }
        getLogger().info("Dismantle enabled. Use /dismantle to get the item.");
    }

    // ---- Energy hook ----------------------------------------------------
    public interface Energy {
        boolean tryConsume(Player player, int amount);
        int get(Player player);
    }

    /** Minimal in-memory energy: max N, regenerates regenPerSecond. */
    static final class SimpleEnergy implements Energy {
        private final Map<UUID, Integer> values = new HashMap<>();
        private final int max;

        SimpleEnergy(JavaPlugin plugin, int max, int regenPerSecond) {
            this.max = max;
            plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
                for (Player p : plugin.getServer().getOnlinePlayers()) {
                    values.merge(p.getUniqueId(), regenPerSecond, (a, b) -> Math.min(this.max, a + b));
                }
            }, 20L, 20L);
        }

        @Override public int get(Player p) { return values.getOrDefault(p.getUniqueId(), max); }

        @Override public boolean tryConsume(Player p, int amount) {
            int cur = get(p);
            if (cur < amount) return false;
            values.put(p.getUniqueId(), cur - amount);
            return true;
        }
    }

    // ---- Item -----------------------------------------------------------
    private ItemStack createItem() {
        ItemStack item = new ItemStack(ITEM_MATERIAL);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(ChatColor.DARK_RED + "" + ChatColor.BOLD + "Dismantle");
        meta.setLore(List.of(
                ChatColor.GRAY + "Right-click to unleash a piercing slash.",
                ChatColor.DARK_GRAY + "Range 16 | 5 hearts | 15s cooldown | 20 energy"));
        meta.setUnbreakable(true);
        meta.addItemFlags(ItemFlag.HIDE_UNBREAKABLE, ItemFlag.HIDE_ATTRIBUTES);
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private boolean isDismantleItem(ItemStack item) {
        if (item == null || item.getType() != ITEM_MATERIAL || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(itemKey, PersistentDataType.BYTE);
    }

    // ---- Command --------------------------------------------------------
    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Players only.");
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("cast")) {
            cast(player);
            return true;
        }
        if (!player.hasPermission("dismantle.give")) {
            player.sendMessage(ChatColor.RED + "You don't have permission to get the Dismantle item.");
            return true;
        }
        Map<Integer, ItemStack> leftover = player.getInventory().addItem(createItem());
        for (ItemStack extra : leftover.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), extra);
        }
        player.sendMessage(ChatColor.DARK_RED + "Dismantle" + ChatColor.GRAY + " given. Right-click to cast.");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        return args.length == 1 ? List.of("cast") : List.of();
    }

    // ---- Trigger --------------------------------------------------------
    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (!isDismantleItem(e.getPlayer().getInventory().getItemInMainHand())) return;
        e.setCancelled(true);
        cast(e.getPlayer());
    }

    // ---- Ability --------------------------------------------------------
    private void actionBar(Player p, String msg) {
        p.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(msg));
    }

    public void cast(Player player) {
        if (!player.hasPermission("dismantle.use")) {
            player.sendMessage(ChatColor.RED + "You can't use Dismantle.");
            return;
        }
        long now = System.currentTimeMillis();
        long readyAt = cooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now < readyAt) {
            actionBar(player, ChatColor.DARK_RED + String.format("Dismantle: %.1fs", (readyAt - now) / 1000.0));
            return;
        }
        if (!energy.tryConsume(player, ENERGY_COST)) {
            actionBar(player, ChatColor.RED + "Not enough energy (" + ENERGY_COST + " needed)");
            return;
        }
        cooldowns.put(player.getUniqueId(), now + COOLDOWN_MS);
        fire(player);
    }

    private void fire(Player player) {
        World world = player.getWorld();
        Location eye = player.getEyeLocation();
        Vector dir = eye.getDirection().normalize();
        Vector origin = eye.toVector();

        player.swingMainHand();
        world.playSound(eye, Sound.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 1.2f, 1.9f);
        world.playSound(eye, Sound.ITEM_TRIDENT_RIPTIDE_1, SoundCategory.PLAYERS, 0.35f, 2.0f);
        spawnCastArc(eye, dir);

        double maxDist = RANGE;
        RayTraceResult blockHit = world.rayTraceBlocks(eye, dir, RANGE, FluidCollisionMode.NEVER, true);
        if (blockHit != null && blockHit.getHitPosition() != null) {
            maxDist = Math.min(RANGE, blockHit.getHitPosition().distance(origin));
        }

        Vector end = origin.clone().add(dir.clone().multiply(maxDist));
        BoundingBox sweep = BoundingBox.of(origin, end).expand(2.0);

        List<LivingEntity> targets = new ArrayList<>();
        List<Double> dists = new ArrayList<>();
        for (Entity ent : world.getNearbyEntities(sweep)) {
            if (!(ent instanceof LivingEntity living)) continue;
            if (ent.equals(player) || ent.isDead()) continue;
            if (ent instanceof Player p && p.getGameMode() == GameMode.SPECTATOR) continue;
            RayTraceResult r = living.getBoundingBox().expand(HIT_PADDING).rayTrace(origin, dir, maxDist);
            if (r != null) {
                targets.add(living);
                dists.add(r.getHitPosition().distance(origin));
            }
        }

        // Sort nearest-first.
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < targets.size(); i++) order.add(i);
        order.sort((a, b) -> Double.compare(dists.get(a), dists.get(b)));

        Set<UUID> damaged = new HashSet<>();
        for (int idx : order) {
            if (damaged.size() >= MAX_TARGETS) break;
            LivingEntity t = targets.get(idx);
            if (!damaged.add(t.getUniqueId())) continue;
            dealTrueDamage(t, player);
            onImpact(t, dir);
        }

        drawTrail(world, eye, dir, maxDist);
    }

    /**
     * Armor-piercing damage. A tiny normal hit goes first so knockback, the hurt
     * animation, kill credit and other plugins' PvP protection all still work.
     * The rest is removed straight from absorption/health, so armor, Protection
     * and Resistance can't reduce it.
     */
    private void dealTrueDamage(LivingEntity target, Player source) {
        if (target instanceof Player p && p.getGameMode() == GameMode.CREATIVE) return;

        double before = target.getHealth() + target.getAbsorptionAmount();
        target.setNoDamageTicks(0);
        target.damage(1.0, source);
        double after = target.getHealth() + target.getAbsorptionAmount();
        if (after >= before || target.isDead()) return; // hit was blocked (PvP off, region protection, etc.)

        double remaining = DAMAGE;
        double absorption = target.getAbsorptionAmount();
        if (absorption > 0) {
            double taken = Math.min(absorption, remaining);
            target.setAbsorptionAmount(absorption - taken);
            remaining -= taken;
        }
        if (remaining > 0) {
            double newHealth = target.getHealth() - remaining;
            target.setHealth(Math.max(0.0, newHealth));
        }
    }

    // ---- Visuals --------------------------------------------------------
    private static final Particle.DustOptions BRIGHT = new Particle.DustOptions(Color.fromRGB(210, 10, 20), 0.6f);
    private static final Particle.DustOptions DARK = new Particle.DustOptions(Color.fromRGB(90, 0, 15), 0.7f);
    private static final Particle.DustOptions HOT = new Particle.DustOptions(Color.fromRGB(255, 40, 40), 0.9f);
    private static final Particle.DustOptions FAR = new Particle.DustOptions(Color.fromRGB(70, 0, 12), 0.35f);

    /** Thin line: dense/bright up close, sparse/tiny at range. */
    private void drawTrail(World world, Location eye, Vector dir, double length) {
        Location start = eye.clone().add(dir.clone().multiply(0.8)).subtract(0, 0.15, 0);
        double d = 0;
        boolean alt = false;
        while (d < length) {
            Location p = start.clone().add(dir.clone().multiply(d));
            double t = d / RANGE;
            Particle.DustOptions opt = t > 0.55 ? FAR : (alt ? DARK : BRIGHT);
            world.spawnParticle(Particle.DUST, p, 1, 0, 0, 0, 0, opt, true);
            if (d < 6.0) {
                world.spawnParticle(Particle.CRIMSON_SPORE, p, 1, 0.02, 0.02, 0.02, 0);
            }
            alt = !alt;
            d += 0.3 + t * 0.9;
        }
    }

    private void spawnCastArc(Location eye, Vector dir) {
        World w = eye.getWorld();
        Vector right = dir.clone().crossProduct(new Vector(0, 1, 0));
        if (right.lengthSquared() < 1e-6) right = new Vector(1, 0, 0);
        right.normalize();
        Vector up = right.clone().crossProduct(dir).normalize();
        Location c = eye.clone().add(dir.clone().multiply(1.4));
        for (int i = 0; i <= 8; i++) {
            double k = (i / 8.0) * 2 - 1;
            Location p = c.clone().add(right.clone().multiply(k * 0.8)).add(up.clone().multiply(-k * 0.5));
            w.spawnParticle(Particle.DUST, p, 1, 0, 0, 0, 0, HOT);
        }
    }

    private void onImpact(LivingEntity target, Vector dir) {
        World w = target.getWorld();
        Location center = target.getLocation().add(0, target.getHeight() * 0.5, 0);

        Vector right = dir.clone().crossProduct(new Vector(0, 1, 0));
        if (right.lengthSquared() < 1e-6) right = new Vector(1, 0, 0);
        right.normalize();
        Vector up = right.clone().crossProduct(dir).normalize();

        double halfW = Math.max(0.6, target.getWidth());
        double halfH = Math.max(0.6, target.getHeight() * 0.6);
        int steps = 14;
        for (int i = 0; i <= steps; i++) {
            double k = (i / (double) steps) * 2 - 1;
            Location p = center.clone()
                    .add(right.clone().multiply(k * halfW))
                    .add(up.clone().multiply(-k * halfH));
            w.spawnParticle(Particle.DUST, p, 1, 0, 0, 0, 0, i % 2 == 0 ? HOT : DARK, true);
            if (i % 3 == 0) w.spawnParticle(Particle.CRIMSON_SPORE, p, 2, 0.05, 0.05, 0.05, 0);
        }
        w.spawnParticle(Particle.DAMAGE_INDICATOR, center, 6, 0.25, 0.35, 0.25, 0.1);
        w.spawnParticle(Particle.CRIT, center, 10, 0.3, 0.4, 0.3, 0.25);

        w.playSound(center, Sound.ENTITY_PLAYER_ATTACK_CRIT, SoundCategory.PLAYERS, 1.0f, 1.5f);
        w.playSound(center, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, SoundCategory.PLAYERS, 0.8f, 1.8f);
    }
}
