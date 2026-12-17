package net.tfminecraft.rpcharacters.focus;

import java.util.List;
import java.util.Locale;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.utils.Texts;

public final class FocusCommand implements CommandExecutor, TabCompleter {
    public static final String PERMISSION = "rpchar.focus.admin";
    private static final List<String> VALUES = List.of("get", "set", "add", "remove", "reset");
    private final RPCharacters plugin;

    public FocusCommand(RPCharacters plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission(PERMISSION)) {
            Texts.noPermission(sender);
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            boolean loaded = plugin.reloadFocusConfig();
            if (loaded) {
                Texts.staff(sender, "focus.reloaded");
            } else {
                Texts.error(sender, "focus.reload-failed");
            }
            return true;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("restore")) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                Texts.error(sender, "common.player-not-online", "player", args[1]);
                return true;
            }
            FocusService focus = RPCharacters.getFocusService();
            if (focus == null || !focus.restore(target)) {
                Texts.error(sender, "focus.restore-failed", "player", target.getName());
                return true;
            }
            Texts.staff(sender, "focus.restored", "player", target.getName(), "points", focus.getPoints(target), "max", focus.getMax());
            return true;
        }
        if (args.length >= 2 && VALUES.contains(args[0].toLowerCase(Locale.ROOT))) {
            String action = args[0].toLowerCase(Locale.ROOT);
            boolean numeric = List.of("set", "add", "remove").contains(action);
            if (args.length != (numeric ? 3 : 2)) {
                Texts.usage(sender, "focus.usage");
                return true;
            }
            int amount = 0;
            if (numeric) {
                try {
                    amount = Integer.parseInt(args[2]);
                    if (action.equals("remove") && amount < 0) throw new NumberFormatException();
                } catch (NumberFormatException ex) {
                    Texts.error(sender, "focus.bad-amount");
                    return true;
                }
            }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                Texts.error(sender, "common.player-not-online", "player", args[1]);
                return true;
            }
            FocusService focus = RPCharacters.getFocusService();
            if (focus == null || focus.getLoadedPoints(target) < 0) {
                Texts.error(sender, "focus.unavailable", "player", target.getName());
                return true;
            }
            if (!action.equals("get")) {
                if (action.equals("reset")) amount = focus.getMax();
                if (action.equals("remove")) amount = -amount;
                if (!focus.editPoints(target, amount, action.equals("add") || action.equals("remove"))) {
                    Texts.error(sender, "focus.save-failed", "player", target.getName());
                    return true;
                }
            }
            Texts.staff(sender, "focus.points", "player", target.getName(), "points", focus.getLoadedPoints(target), "max", focus.getMax());
            return true;
        }
        Texts.usage(sender, "focus.usage");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission(PERMISSION)) return List.of();
        if (args.length == 1) {
            return List.of("restore", "reload", "get", "set", "add", "remove", "reset").stream()
                    .filter(value -> value.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("restore") || VALUES.contains(args[0].toLowerCase(Locale.ROOT)))) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return Bukkit.getOnlinePlayers().stream().map(Player::getName)
                    .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix)).sorted().toList();
        }
        return List.of();
    }
}
