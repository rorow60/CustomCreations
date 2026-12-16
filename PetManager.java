package dev.customcreations;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Makes pet armor stands follow their owner. Works for Java and Bedrock (Geyser) players
 * because the pet is just an armor stand that moves; no client-side animation is needed.
 */
public final class PetManager {

    private final CustomCreationsPlugin plugin;
    private final Map<UUID, ArmorStand> pets = new HashMap<>();
    private long tick;

    public PetManager(CustomCreationsPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        for (World w : Bukkit.getWorlds()) {
            for (ArmorStand s : w.getEntitiesByClass(ArmorStand.class)) {
                String id = s.getPersistentDataContainer().get(plugin.standKey(), PersistentDataType.STRING);
                Creation c = plugin.creation(id);
                if (c != null && c.kind() == Creation.Kind.PET) track(s);
            }
        }
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::run, 20L, 2L);
    }

    public void track(ArmorStand stand) {
        pets.put(stand.getUniqueId(), stand);
    }

    public void forget(ArmorStand stand) {
        pets.remove(stand.getUniqueId());
    }

    private void run() {
        tick += 2;
        Iterator<ArmorStand> it = pets.values().iterator();
        while (it.hasNext()) {
            ArmorStand pet = it.next();
            if (!pet.isValid()) {
                it.remove();
                continue;
            }
            String owner = pet.getPersistentDataContainer().get(plugin.ownerKey(), PersistentDataType.STRING);
            if (owner == null) continue;
            Player player;
            try {
                player = Bukkit.getPlayer(UUID.fromString(owner));
            } catch (IllegalArgumentException ex) {
                continue;
            }
            if (player == null || !player.isOnline()) continue;
            follow(pet, player);
        }
    }

    private void follow(ArmorStand pet, Player player) {
        double stopDistance = plugin.getConfig().getDouble("pets.follow-stop-distance", 2.5);
        double teleportDistance = plugin.getConfig().getDouble("pets.teleport-distance", 24.0);

        Location from = pet.getLocation();
        Location to = player.getLocation();

        // different world or too far away: snap next to the owner
        if (!from.getWorld().equals(to.getWorld()) || from.distanceSquared(to) > teleportDistance * teleportDistance) {
            double g = groundY(to.getWorld(), to.getBlockX(), to.getY(), to.getBlockZ());
            pet.teleport(new Location(to.getWorld(), to.getX(), g - CustomCreationsPlugin.STAND_OFFSET, to.getZ(), to.getYaw() + 180f, 0f));
            return;
        }

        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);

        double nx = from.getX();
        double nz = from.getZ();
        boolean moving = dist > stopDistance;
        float yaw = from.getYaw();
        if (dist > 0.05) {
            yaw = (float) Math.toDegrees(Math.atan2(-dx, dz)); // model front = entity forward
        }

        double currentBase = from.getY() + CustomCreationsPlugin.STAND_OFFSET;
        if (moving) {
            double speed = Math.min(0.35, 0.10 + (dist - stopDistance) * 0.05);
            double tx = nx + dx / dist * speed;
            double tz = nz + dz / dist * speed;
            Block feet = from.getWorld().getBlockAt((int) Math.floor(tx), (int) Math.floor(currentBase + 0.1), (int) Math.floor(tz));
            if (feet.isPassable()) {
                nx = tx;
                nz = tz;
            }
        }

        double ground = groundY(from.getWorld(), (int) Math.floor(nx), to.getY(), (int) Math.floor(nz));
        double base = currentBase + Math.max(-0.25, Math.min(0.25, ground - currentBase)); // smooth steps
        double bob = moving ? Math.abs(Math.sin(tick * 0.6)) * 0.07 : Math.sin(tick * 0.12) * 0.01;

        Location next = new Location(from.getWorld(), nx, base + bob - CustomCreationsPlugin.STAND_OFFSET, nz, yaw, 0f);
        if (next.distanceSquared(from) > 1.0E-6 || Math.abs(yaw - from.getYaw()) > 0.5f) {
            pet.teleport(next);
        }
    }

    /** Y of the first solid block surface at or below the owner's height (searching a few blocks). */
    private double groundY(World world, int x, double ownerY, int z) {
        int top = (int) Math.floor(ownerY) + 1;
        for (int y = top; y >= top - 7; y--) {
            Block b = world.getBlockAt(x, y, z);
            if (b.getType().isSolid()) return y + 1.0;
        }
        return ownerY;
    }
}
