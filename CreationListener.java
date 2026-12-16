package dev.customcreations;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import net.kyori.adventure.text.Component;

import java.util.UUID;

/**
 * Furniture/pets are invisible armor stands wearing the model as a helmet.
 * Armor stands + head items are what Geyser can show to Bedrock players
 * (Bedrock has no item_display entities).
 */
public final class CreationListener implements Listener {

    private final CustomCreationsPlugin plugin;

    public CreationListener(CustomCreationsPlugin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ placing

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) return;
        ItemStack item = e.getItem();
        Creation c = plugin.creationOf(item);
        if (c == null || c.kind() == Creation.Kind.WEAPON) return;

        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!p.hasPermission("customcreations.place")) {
            p.sendActionBar(Component.text("Tu n'as pas la permission de poser ca."));
            return;
        }

        Block clicked = e.getClickedBlock();
        if (clicked == null) return;
        Block base = clicked.isReplaceable() ? clicked : clicked.getRelative(e.getBlockFace());
        if (!(base.getType().isAir() || base.isReplaceable())) {
            p.sendActionBar(Component.text("Pas assez de place ici."));
            return;
        }

        float yaw = Math.round((p.getLocation().getYaw() + 180f) / 45f) * 45f;
        Location loc = new Location(base.getWorld(), base.getX() + 0.5,
                base.getY() - CustomCreationsPlugin.STAND_OFFSET, base.getZ() + 0.5, yaw, 0f);

        ArmorStand stand = spawn(c, loc, p.getUniqueId());
        base.getWorld().playSound(base.getLocation().add(0.5, 0.5, 0.5), Sound.BLOCK_WOOD_PLACE, 1f, 1f);

        if (c.kind() == Creation.Kind.PET) plugin.pets().track(stand);
        if (p.getGameMode() != GameMode.CREATIVE) {
            ItemStack hand = p.getInventory().getItemInMainHand();
            hand.setAmount(hand.getAmount() - 1);
        }
    }

    private ArmorStand spawn(Creation c, Location loc, UUID owner) {
        World w = loc.getWorld();
        ItemStack model = plugin.createItem(c, 1);
        return w.spawn(loc, ArmorStand.class, stand -> {
            stand.setVisible(false);
            stand.setGravity(false);
            stand.setBasePlate(false);
            stand.setArms(false);
            stand.setSmall(false);
            stand.setMarker(false);
            stand.setSilent(true);
            stand.setPersistent(true);
            stand.setCanMove(false);
            stand.setCollidable(false);
            stand.setDisabledSlots(EquipmentSlot.HAND, EquipmentSlot.OFF_HAND, EquipmentSlot.HEAD,
                    EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET);
            stand.getEquipment().setHelmet(model);
            stand.getPersistentDataContainer().set(plugin.standKey(), PersistentDataType.STRING, c.id());
            stand.getPersistentDataContainer().set(plugin.ownerKey(), PersistentDataType.STRING, owner.toString());
        });
    }

    // ------------------------------------------------------------------ interacting / breaking

    private String creationIdOf(Entity entity) {
        if (!(entity instanceof ArmorStand)) return null;
        return entity.getPersistentDataContainer().get(plugin.standKey(), PersistentDataType.STRING);
    }

    private boolean canBreak(Player p, ArmorStand stand) {
        if (p.hasPermission("customcreations.admin")) return true;
        if (plugin.getConfig().getBoolean("placement.allow-anyone-to-break", false)) return true;
        String owner = stand.getPersistentDataContainer().get(plugin.ownerKey(), PersistentDataType.STRING);
        return owner != null && owner.equals(p.getUniqueId().toString());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDamage(EntityDamageEvent e) {
        String id = creationIdOf(e.getEntity());
        if (id == null) return;
        e.setCancelled(true); // fire, explosions, arrows... never hurt a decoration

        if (!(e instanceof EntityDamageByEntityEvent byEntity) || !(byEntity.getDamager() instanceof Player p)) return;
        ArmorStand stand = (ArmorStand) e.getEntity();
        Creation c = plugin.creation(id);
        if (c == null) return;
        if (!canBreak(p, stand)) {
            p.sendActionBar(Component.text("Cette creation ne t'appartient pas."));
            return;
        }
        plugin.pets().forget(stand);
        Location at = stand.getLocation().add(0, CustomCreationsPlugin.STAND_OFFSET, 0);
        stand.remove();
        at.getWorld().playSound(at, Sound.BLOCK_WOOD_BREAK, 1f, 1f);
        if (p.getGameMode() != GameMode.CREATIVE) {
            at.getWorld().dropItemNaturally(at.add(0, 0.3, 0), plugin.createItem(c, 1));
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRightClickStand(PlayerInteractAtEntityEvent e) {
        String id = creationIdOf(e.getRightClicked());
        if (id == null) return;
        e.setCancelled(true);
        Creation c = plugin.creation(id);
        ArmorStand stand = (ArmorStand) e.getRightClicked();
        // right click = rotate decorations by 22.5 degrees (owner / admin only)
        if (c != null && c.kind() == Creation.Kind.FURNITURE && canBreak(e.getPlayer(), stand)) {
            stand.setRotation(stand.getLocation().getYaw() + 22.5f, 0f);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onManipulate(PlayerArmorStandManipulateEvent e) {
        if (creationIdOf(e.getRightClicked()) != null) e.setCancelled(true);
    }

    // ------------------------------------------------------------------ pets persistence

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent e) {
        for (Entity entity : e.getEntities()) {
            String id = creationIdOf(entity);
            Creation c = plugin.creation(id);
            if (c != null && c.kind() == Creation.Kind.PET) plugin.pets().track((ArmorStand) entity);
        }
    }
}
