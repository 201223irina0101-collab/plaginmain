package ru.skyforge;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;

class Features implements Listener {
    private final SkyForge pl;
    private final Map<UUID, Long> combat = new HashMap<>();
    private final Map<String, TextDisplay> tops = new HashMap<>();

    Features(SkyForge pl) {
        this.pl = pl;
        Bukkit.getScheduler().runTaskTimer(pl, this::holograms, 100, 600);
        Bukkit.getScheduler().runTaskTimer(pl, this::refill, 6000, 6000);
    }
    private void set(String k, Object v) { pl.data.set(k, v); pl.save(); }
    private Set<String> keys(String path) {
        var s = pl.data.getConfigurationSection(path);
        return s == null ? Set.of() : s.getKeys(false);
    }

    boolean command(Player p, String c, String[] a) {
        boolean admin = p.hasPermission("skyforge.admin");
        String arg = a.length > 0 ? a[0].toLowerCase() : "";
        switch (c) {
            case "setwarp", "delwarp", "warp", "warps" -> warp(p, c, arg, admin);
            case "settop", "deltop" -> {
                if (!admin || !List.of("money", "clans", "time").contains(arg)) { p.sendMessage("§cАдмин: /" + c + " money|clans|time"); return true; }
                set("top." + arg, c.equals("settop") ? p.getLocation().add(0, 2, 0) : null);
                holograms();
            }
            case "setmine", "setmani" -> {
                Location l1 = pl.extras.pos1.get(p.getUniqueId()), l2 = pl.extras.pos2.get(p.getUniqueId());
                if (!admin || l1 == null || l2 == null || l1.getWorld() != l2.getWorld()) { p.sendMessage("§cАдмин: выдели 2 точки (/rgg), потом /setmine"); return true; }
                long volume = (Math.abs(l1.getBlockX() - l2.getBlockX()) + 1L) * (Math.abs(l1.getBlockY() - l2.getBlockY()) + 1) * (Math.abs(l1.getBlockZ() - l2.getBlockZ()) + 1);
                if (volume > 20000) { p.sendMessage("§cМаксимум 20000 блоков"); return true; }
                pl.data.set("mine.a", l1);
                set("mine.b", l2);
                refill();
                p.sendMessage("§aШахта создана, обновляется каждые 5 минут");
            }
            default -> { return false; }
        }
        return true;
    }

    private void warp(Player p, String c, String name, boolean admin) {
        if (c.equals("warps") || name.isEmpty()) { p.sendMessage("§eВарпы: " + keys("warps")); return; }
        if (!name.matches("[a-zа-я0-9_]{1,16}")) { p.sendMessage("§cИмя: буквы и цифры"); return; }
        String k = "warps." + name, me = p.getUniqueId().toString(), owner = pl.data.getString(k + ".owner");
        if (c.equals("warp")) {
            Location l = pl.data.getLocation(k + ".loc");
            if (l != null) p.teleport(l); else p.sendMessage("§cНет такого варпа");
            return;
        }
        if (owner != null && !owner.equals(me) && !admin) { p.sendMessage("§cЭто чужой варп"); return; }
        if (c.equals("delwarp")) { set(k, null); p.sendMessage("§aВарп удалён"); return; }
        int max = admin ? 1000 : pl.rank(p) >= 7 ? 6 : pl.rank(p) >= 6 ? 3 : 0;
        long mine = keys("warps").stream().filter(w -> me.equals(pl.data.getString("warps." + w + ".owner"))).count();
        if (owner == null && mine >= max) { p.sendMessage("§cТвой лимит варпов: " + max); return; }
        pl.data.set(k + ".owner", me);
        set(k + ".loc", p.getLocation());
        p.sendMessage("§aВарп " + name + " создан");
    }

    // Топы
    private boolean isAdmin(OfflinePlayer o) { return o.isOp() || pl.data.getBoolean("admin." + o.getUniqueId()); }
    private void holograms() {
        for (String type : List.of("money", "clans", "time")) {
            TextDisplay old = tops.remove(type);
            if (old != null) old.remove();
            Location l = pl.data.getLocation("top." + type);
            if (l == null || !l.getWorld().isChunkLoaded(l.getBlockX() >> 4, l.getBlockZ() >> 4)) continue;
            Map<String, Long> values = new HashMap<>();
            if (type.equals("clans")) for (String n : keys("clans")) values.put(n, pl.data.getLong("clans." + n + ".xp") / 100 + 1);
            else for (OfflinePlayer o : Bukkit.getOfflinePlayers()) {
                if (o.getName() == null || isAdmin(o)) continue;
                values.put(o.getName(), type.equals("money") ? pl.bal(o.getUniqueId()) : o.getStatistic(Statistic.PLAY_ONE_MINUTE) / 72000L);
            }
            StringBuilder text = new StringBuilder(type.equals("money") ? "§6§lТоп по балансу" : type.equals("clans") ? "§b§lТоп кланов (уровень)" : "§a§lТоп по времени (часы)");
            int[] place = {0};
            values.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(10)
                .forEach(e -> text.append("\n§e").append(++place[0]).append(". §f").append(e.getKey()).append(" §7- §a").append(e.getValue()));
            tops.put(type, l.getWorld().spawn(l, TextDisplay.class, d -> {
                d.setText(text.toString());
                d.setBillboard(Display.Billboard.CENTER);
                d.setPersistent(false);
            }));
        }
    }

    // Авто-шахта
    boolean inMine(Block b) {
        Location a = pl.data.getLocation("mine.a"), c = pl.data.getLocation("mine.b");
        return a != null && c != null && b.getWorld().equals(a.getWorld())
            && between(b.getX(), a.getBlockX(), c.getBlockX()) && between(b.getY(), a.getBlockY(), c.getBlockY()) && between(b.getZ(), a.getBlockZ(), c.getBlockZ());
    }
    private static boolean between(int v, int a, int b) { return v >= Math.min(a, b) && v <= Math.max(a, b); }
    private void refill() {
        Location a = pl.data.getLocation("mine.a"), b = pl.data.getLocation("mine.b");
        if (a == null || b == null) return;
        World w = a.getWorld();
        int top = Math.max(a.getBlockY(), b.getBlockY());
        for (Player p : w.getPlayers())
            if (inMine(p.getLocation().getBlock())) p.teleport(new Location(w, p.getLocation().getX(), top + 1, p.getLocation().getZ()));
        var r = ThreadLocalRandom.current();
        for (int x = Math.min(a.getBlockX(), b.getBlockX()); x <= Math.max(a.getBlockX(), b.getBlockX()); x++)
            for (int y = Math.min(a.getBlockY(), b.getBlockY()); y <= top; y++)
                for (int z = Math.min(a.getBlockZ(), b.getBlockZ()); z <= Math.max(a.getBlockZ(), b.getBlockZ()); z++) {
                    int n = r.nextInt(100);
                    Material m = n < 60 ? Material.STONE : n < 75 ? Material.COAL_ORE : n < 87 ? Material.IRON_ORE
                        : n < 94 ? Material.GOLD_ORE : n < 98 ? Material.DIAMOND_ORE : Material.EMERALD_ORE;
                    w.getBlockAt(x, y, z).setType(m, false);
                }
    }

    // Бой и перезарядки
    private boolean fighting(Player p) { return combat.getOrDefault(p.getUniqueId(), 0L) > System.currentTimeMillis(); }
    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR) public void hit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player v)) return;
        Entity d = e.getDamager();
        if (d instanceof Projectile pr && pr.getShooter() instanceof Player s) d = s;
        if (!(d instanceof Player a) || a == v) return;
        for (Player p : List.of(a, v)) {
            if (!fighting(p)) p.sendMessage("§cБой! 30 секунд нельзя телепортироваться и выходить");
            combat.put(p.getUniqueId(), System.currentTimeMillis() + 30_000);
            if (p.getGameMode() == GameMode.SURVIVAL) { p.setFlying(false); p.setAllowFlight(false); }
        }
    }
    @EventHandler(ignoreCancelled = true) public void teleport(PlayerTeleportEvent e) {
        var cause = e.getCause();
        if (fighting(e.getPlayer()) && (cause == PlayerTeleportEvent.TeleportCause.PLUGIN || cause == PlayerTeleportEvent.TeleportCause.COMMAND)) {
            e.setCancelled(true);
            e.getPlayer().sendMessage("§cНельзя телепортироваться в бою");
        }
    }
    @EventHandler(ignoreCancelled = true) public void fly(PlayerCommandPreprocessEvent e) {
        if (fighting(e.getPlayer()) && e.getMessage().toLowerCase().matches("/(skyforge:)?fly\\b.*")) e.setCancelled(true);
    }
    @EventHandler(priority = EventPriority.LOW) public void quit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        var reason = e.getReason();
        if (fighting(p) && (reason == PlayerQuitEvent.QuitReason.DISCONNECTED || reason == PlayerQuitEvent.QuitReason.TIMED_OUT)) {
            p.setHealth(0);
            Bukkit.broadcastMessage("§c" + p.getName() + " вышел во время боя и погиб");
        }
        combat.remove(p.getUniqueId());
    }
    @EventHandler public void death(PlayerDeathEvent e) { combat.remove(e.getEntity().getUniqueId()); }

    private void cooldown(Player p, Material m, int seconds) {
        Bukkit.getScheduler().runTask(pl, () -> p.setCooldown(m, seconds * 20));
    }
    @EventHandler(ignoreCancelled = true) public void launch(ProjectileLaunchEvent e) {
        if (!(e.getEntity().getShooter() instanceof Player p)) return;
        if (e.getEntity() instanceof EnderPearl) cooldown(p, Material.ENDER_PEARL, 15);
        else if (e.getEntity() instanceof ThrownPotion t) cooldown(p, t.getItem().getType(), 5);
    }
    @EventHandler(ignoreCancelled = true) public void eat(PlayerItemConsumeEvent e) {
        Material m = e.getItem().getType();
        cooldown(e.getPlayer(), m, m == Material.ENCHANTED_GOLDEN_APPLE ? 10 : m == Material.POTION ? 5 : 3);
    }
}
