package dev.customcreations;

import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

public final class CustomCreationsPlugin extends JavaPlugin {

    /** Namespace used by the resource pack / Geyser mappings (assets/customcreations). */
    public static final String NAMESPACE = "customcreations";

    /**
     * Armor stand placement maths. A head item renders 1:1 at display scale 1.6 and its model
     * centre sits 1.6875 blocks above the stand's feet, so model y=0 is 1.1875 above the feet.
     * Must match STAND_OFFSET in tools/convert.py.
     */
    public static final double STAND_OFFSET = 1.1875;

    private final Map<String, Creation> creations = new LinkedHashMap<>();
    private NamespacedKey itemKey;
    private NamespacedKey standKey;
    private NamespacedKey ownerKey;
    private PetManager pets;
    private PackService packs;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        itemKey = new NamespacedKey(this, "item_id");
        standKey = new NamespacedKey(this, "creation_id");
        ownerKey = new NamespacedKey(this, "owner");

        loadCreations();

        packs = new PackService(this);
        packs.start();

        pets = new PetManager(this);
        pets.start();

        getServer().getPluginManager().registerEvents(new CreationListener(this), this);

        CcCommand cmd = new CcCommand(this);
        if (getCommand("cc") != null) {
            getCommand("cc").setExecutor(cmd);
            getCommand("cc").setTabCompleter(cmd);
        }
        getLogger().info(creations.size() + " creations chargees.");
    }

    @Override
    public void onDisable() {
        if (packs != null) packs.stop();
    }

    public void reload() {
        reloadConfig();
        packs.stop();
        packs.start();
    }

    private void loadCreations() {
        creations.clear();
        try (InputStream in = getResource("creations.yml")) {
            if (in == null) throw new IllegalStateException("creations.yml manquant dans le jar");
            YamlConfiguration yml = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
            ConfigurationSection root = yml.getConfigurationSection("creations");
            if (root == null) return;
            for (String id : root.getKeys(false)) {
                ConfigurationSection s = root.getConfigurationSection(id);
                if (s == null) continue;
                Material base = Material.matchMaterial(s.getString("base", "PAPER"));
                creations.put(id, new Creation(id, s.getString("name", id),
                        Creation.Kind.parse(s.getString("kind", "furniture")),
                        base == null ? Material.PAPER : base));
            }
        } catch (Exception ex) {
            getLogger().severe("Impossible de charger creations.yml : " + ex.getMessage());
        }
    }

    public Collection<Creation> creations() { return creations.values(); }

    public Creation creation(String id) { return id == null ? null : creations.get(id); }

    public NamespacedKey standKey() { return standKey; }

    public NamespacedKey ownerKey() { return ownerKey; }

    public PetManager pets() { return pets; }

    public PackService packs() { return packs; }

    /** Builds the custom item: base material + item_model component (+ PDC tag). */
    public ItemStack createItem(Creation c, int amount) {
        ItemStack item = new ItemStack(c.base(), Math.max(1, amount));
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key(NAMESPACE, c.id()));
        item.setData(DataComponentTypes.ITEM_NAME, Component.text(c.name()));
        // Bedrock cannot stack wearable custom items, keep Java in sync with the Geyser mapping.
        item.setData(DataComponentTypes.MAX_STACK_SIZE, 1);
        item.editMeta(meta -> meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, c.id()));
        return item;
    }

    /** Returns the creation an item stack represents, or null. */
    public Creation creationOf(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        String id = item.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
        return creation(id);
    }
}
