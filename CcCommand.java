package dev.customcreations;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class CcCommand implements CommandExecutor, TabCompleter {

    private final CustomCreationsPlugin plugin;

    public CcCommand(CustomCreationsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("customcreations.admin")) {
            sender.sendMessage(Component.text("Permission refusee."));
            return true;
        }
        if (args.length == 0) {
            sender.sendMessage(Component.text("/cc give <joueur> <id> [quantite] | /cc list | /cc pack [joueur] | /cc reload"));
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "list" -> {
                for (Creation c : plugin.creations()) {
                    sender.sendMessage(Component.text(c.id() + " - " + c.name() + " (" + c.kind().name().toLowerCase(Locale.ROOT) + ")"));
                }
            }
            case "give" -> {
                if (args.length < 3) {
                    sender.sendMessage(Component.text("/cc give <joueur> <id> [quantite]"));
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[1]);
                Creation c = plugin.creation(args[2]);
                if (target == null || c == null) {
                    sender.sendMessage(Component.text("Joueur ou creation introuvable (/cc list)."));
                    return true;
                }
                int amount = 1;
                if (args.length >= 4) {
                    try {
                        amount = Math.max(1, Math.min(64, Integer.parseInt(args[3])));
                    } catch (NumberFormatException ignored) {
                    }
                }
                for (int i = 0; i < amount; i++) {
                    ItemStack item = plugin.createItem(c, 1);
                    target.getInventory().addItem(item).values()
                            .forEach(left -> target.getWorld().dropItemNaturally(target.getLocation(), left));
                }
                sender.sendMessage(Component.text(amount + "x " + c.name() + " donne a " + target.getName()));
            }
            case "pack" -> {
                Player target = args.length >= 2 ? Bukkit.getPlayerExact(args[1])
                        : (sender instanceof Player p ? p : null);
                if (target == null) {
                    sender.sendMessage(Component.text("Precise un joueur."));
                } else if (!plugin.packs().sendTo(target)) {
                    sender.sendMessage(Component.text("Aucun pack configure (resource-pack.mode dans config.yml)."));
                }
            }
            case "reload" -> {
                plugin.reload();
                sender.sendMessage(Component.text("Configuration rechargee."));
            }
            default -> sender.sendMessage(Component.text("Sous-commande inconnue."));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            for (String s : List.of("give", "list", "pack", "reload")) {
                if (s.startsWith(args[0].toLowerCase(Locale.ROOT))) out.add(s);
            }
        } else if (args.length == 2 && (args[0].equalsIgnoreCase("give") || args[0].equalsIgnoreCase("pack"))) {
            Bukkit.getOnlinePlayers().forEach(p -> out.add(p.getName()));
        } else if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
            plugin.creations().forEach(c -> out.add(c.id()));
        }
        return out;
    }
}
