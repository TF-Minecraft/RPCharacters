package net.tfminecraft.rpcharacters.professions;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.context.DefaultContextKeys;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.types.PermissionNode;
import net.tfminecraft.rpcharacters.Cache;
import net.tfminecraft.rpcharacters.loaders.ProfessionLoader;
import net.tfminecraft.rpcharacters.loaders.ProfessionsGlobalLoader;
import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.utils.Texts;

public class ProfessionCommandHandler implements CommandExecutor, TabCompleter {
	public static final String COMMAND = "profession";

	private final ProfessionInventoryManager inventoryManager = new ProfessionInventoryManager();

	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		if (!COMMAND.equalsIgnoreCase(command.getName())) {
			return false;
		}
		if (args.length == 0) {
			if (!(sender instanceof Player player)) {
				Texts.playersOnly(sender);
				return true;
			}
			inventoryManager.openMainMenu(player);
			return true;
		}
		String sub = args[0].toLowerCase(Locale.ROOT);
		switch (sub) {
			case "reload" -> {
				if (!ProfessionPermissions.isAdmin(sender)) {
					Texts.noPermission(sender);
					return true;
				}
				reloadProfessions();
				reapplyActiveCharacterPerms();
				Texts.staff(sender, "profession.profession-configs-reloaded");
				return true;
			}
			case "top" -> {
				if (args.length < 2) {
					Texts.usage(sender, "profession.usage-profession-top-profession");
					return true;
				}
				ProfessionTopService.showTop(sender, args[1]);
				return true;
			}
			case "givepoints" -> {
				if (!ProfessionPermissions.isAdmin(sender)) {
					Texts.noPermission(sender);
					return true;
				}
				if (args.length < 4) {
					Texts.usage(sender, "profession.usage-profession-givepoints-profession");
					return true;
				}
				Player target = Bukkit.getPlayerExact(args[2]);
				ProfessionDefinition profession = ProfessionRegistry.getProfession(args[1]);
				if (target == null || profession == null) {
					Texts.error(sender, "profession.invalid-player-profession");
					return true;
				}
				int amount;
				try {
					amount = Integer.parseInt(args[3]);
					if (amount <= 0) throw new NumberFormatException("non-positive amount");
				} catch (NumberFormatException invalid) {
					Texts.error(sender, "profession.amount-must-positive-whole");
					return true;
				}
				ProfessionPointService.grantPoints(target, profession.getId(), amount);
				Texts.staff(sender, "profession.gave-lifetime-points", "player", target.getName(), "amount", amount, "profession", profession.getName());
				return true;
			}
			case "removeupgrade" -> {
				if (!ProfessionPermissions.isAdmin(sender)) {
					Texts.noPermission(sender);
					return true;
				}
				if (args.length < 3) {
					return true;
				}
				Player target = Bukkit.getPlayerExact(args[1]);
				ProfessionUpgradeDefinition upgrade = ProfessionRegistry.getUpgrade(args[2]);
				if (target == null || upgrade == null) {
					Texts.error(sender, "profession.invalid-player-upgrade");
					return true;
				}
				removeUpgradeFromActiveCharacter(target, upgrade, false);
				Texts.staff(sender, "profession.removed-upgrade", "id", upgrade.getId(), "player", target.getName());
				return true;
			}
			case "reset" -> {
				if (!ProfessionPermissions.isAdmin(sender)) {
					Texts.noPermission(sender);
					return true;
				}
				if (args.length < 2) {
					return true;
				}
				Player target = Bukkit.getPlayerExact(args[1]);
				if (target == null) {
					return true;
				}
				resetActiveCharacterUpgrades(target, false);
				Texts.staff(sender, "profession.reset-profession-upgrades", "player", target.getName());
				return true;
			}
			case "restoreall" -> {
				if (!ProfessionPermissions.isAdmin(sender)) {
					Texts.noPermission(sender);
					return true;
				}
				for (Player online : Bukkit.getOnlinePlayers()) {
					PlayerData pd = PlayerManager.get(online);
					if (pd == null) {
						continue;
					}
					RPCharacter character = pd.getActiveCharacter();
					if (character != null) {
						ProfessionIntegrator.apply(online, character);
					}
				}
				Texts.staff(sender, "profession.restoring-perms");
				return true;
			}
			case "refund" -> {
				if (!ProfessionPermissions.isAdmin(sender)) {
					Texts.noPermission(sender);
					return true;
				}
				if (args.length < 2) {
					return true;
				}
				Player target = Bukkit.getPlayerExact(args[1]);
				if (target == null) {
					Texts.error(sender, "profession.no-player-found");
					return true;
				}
				refundActiveCharacter(target);
				Texts.staff(sender, "profession.refunding-all-upgrades", "player", target.getName());
				return true;
			}
			case "fixperms" -> {
				if (!ProfessionPermissions.isAdmin(sender)) {
					Texts.noPermission(sender);
					return true;
				}
				fixPerms(sender);
				return true;
			}
			case "confirm" -> {
				if (!(sender instanceof Player player)) {
					return true;
				}
				ProfessionUpgradeDefinition upgrade = ProfessionListener.pendingRemoval.remove(player);
				if (upgrade == null) {
					Texts.error(player, "profession.nothing-confirm");
					return true;
				}
				removeUpgradeFromActiveCharacter(player, upgrade, true);
				Texts.warning(player, "profession.upgrade-lost", "upgrade", upgrade.getMenuItem().getItemMeta().getDisplayName());
				return true;
			}
			default -> {
				return false;
			}
		}
	}

	public static void reloadProfessions() {
		File dataFolder = RPCharacters.plugin.getDataFolder();
		new ProfessionsGlobalLoader().load(new File(dataFolder, "professions.yml"));
		ProfessionLoader.reload(new File(dataFolder, "professions"));
	}

	public static void reapplyActiveCharacterPerms() {
		for (Player player : Bukkit.getOnlinePlayers()) {
			PlayerData pd = PlayerManager.get(player);
			if (pd == null) {
				continue;
			}
			RPCharacter character = pd.getActiveCharacter();
			if (character != null) {
				ProfessionIntegrator.remove(player, character);
				ProfessionIntegrator.apply(player, character);
			}
		}
	}

	/**
	 * @param forfeitPoints true for a player's own removal, which keeps the upgrade's cost spent so
	 *                      removing and re-buying cannot be used to respec
	 */
	public static void removeUpgradeFromActiveCharacter(Player player, ProfessionUpgradeDefinition upgrade,
			boolean forfeitPoints) {
		PlayerData pd = PlayerManager.get(player);
		if (pd == null) {
			return;
		}
		RPCharacter character = pd.getActiveCharacter();
		if (character == null || !character.hasProfessionUpgrade(upgrade.getId())) {
			return;
		}
		ProfessionIntegrator.removeUpgrade(player, upgrade);
		if (forfeitPoints) {
			character.forfeitProfessionUpgrade(upgrade);
		} else {
			character.removeProfessionUpgrade(upgrade.getId());
		}
		RPCharacters.getPlayerManager().savePlayer(player);
	}

	public static void resetActiveCharacterUpgrades(Player player, boolean message) {
		PlayerData pd = PlayerManager.get(player);
		if (pd == null) {
			return;
		}
		RPCharacter character = pd.getActiveCharacter();
		if (character == null) {
			return;
		}
		for (String upgradeId : new java.util.ArrayList<>(character.getProfessionUpgrades())) {
			ProfessionUpgradeDefinition upgrade = ProfessionRegistry.getUpgrade(upgradeId);
			if (upgrade == null) {
				continue;
			}
			if (message) {
				Texts.warning(player, "profession.upgrade-removed", "upgrade", upgrade.getMenuItem().getItemMeta().getDisplayName());
			}
			ProfessionIntegrator.removeUpgrade(player, upgrade);
		}
		character.clearProfessionUpgrades();
		RPCharacters.getPlayerManager().savePlayer(player);
	}

	public static void refundActiveCharacter(Player player) {
		resetActiveCharacterUpgrades(player, true);
		PlayerData pd = PlayerManager.get(player);
		if (pd != null) {
			RPCharacter character = pd.getActiveCharacter();
			if (character != null) {
				character.clearForfeitedProfessionPoints();
			}
		}
		ProfessionPointService.resetLifetimePoints(player);
	}

	private static void fixPerms(CommandSender sender) {
		LuckPerms luckPerms = LuckPermsProvider.get();
		for (Player player : Bukkit.getOnlinePlayers()) {
			luckPerms.getUserManager().loadUser(player.getUniqueId()).thenAcceptAsync(user -> {
				boolean changed = false;
				for (Node node : user.data().toCollection()) {
					if (node instanceof PermissionNode permissionNode) {
						String permission = permissionNode.getPermission();
						if (permission.toLowerCase(Locale.ROOT).contains("professions")
								&& node.getContexts().contains(DefaultContextKeys.SERVER_KEY, Cache.professionPermContext)) {
							user.data().remove(node);
							changed = true;
						}
					}
				}
				if (changed) {
					luckPerms.getUserManager().saveUser(user);
				}
				new BukkitRunnable() {
					@Override
					public void run() {
						if (!player.isOnline()) return;
						PlayerData current = PlayerManager.get(player);
						RPCharacter character = current != null ? current.getActiveCharacter() : null;
						if (character != null) {
							ProfessionIntegrator.apply(player, character);
						}
					}
				}.runTaskLater(RPCharacters.plugin, 2L);
			});
		}
		Texts.staff(sender, "profession.fixing-profession-permissions-online");
	}

	@Override
	public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
		if (args.length == 0) return Collections.emptyList();
		if (args.length == 1) {
			List<String> subs = new ArrayList<>();
			subs.add("top");
			subs.add("confirm");
			if (ProfessionPermissions.isAdmin(sender)) {
				subs.add("reload");
				subs.add("givepoints");
				subs.add("removeupgrade");
				subs.add("reset");
				subs.add("restoreall");
				subs.add("refund");
				subs.add("fixperms");
			}
			return filter(subs, args[0]);
		}

		String sub = args[0].toLowerCase(Locale.ROOT);
		if (args.length == 2) {
			if (sub.equals("top") || (sub.equals("givepoints") && ProfessionPermissions.isAdmin(sender))) {
				return filter(professionIds(), args[1]);
			}
			if ((sub.equals("removeupgrade") || sub.equals("reset") || sub.equals("refund"))
					&& ProfessionPermissions.isAdmin(sender)) {
				return filter(onlinePlayerNames(), args[1]);
			}
			return Collections.emptyList();
		}

		if (args.length == 3 && ProfessionPermissions.isAdmin(sender)) {
			if (sub.equals("givepoints")) {
				return filter(onlinePlayerNames(), args[2]);
			}
			if (sub.equals("removeupgrade")) {
				return filter(upgradeIds(), args[2]);
			}
		}

		return Collections.emptyList();
	}

	private static List<String> professionIds() {
		List<String> ids = new ArrayList<>();
		for (ProfessionDefinition profession : ProfessionRegistry.getProfessions()) {
			ids.add(profession.getId());
		}
		return ids;
	}

	private static List<String> upgradeIds() {
		List<String> ids = new ArrayList<>();
		for (ProfessionUpgradeDefinition upgrade : ProfessionRegistry.getUpgrades()) {
			ids.add(upgrade.getId());
		}
		return ids;
	}

	private static List<String> onlinePlayerNames() {
		List<String> names = new ArrayList<>();
		for (Player online : Bukkit.getOnlinePlayers()) {
			names.add(online.getName());
		}
		return names;
	}

	private static List<String> filter(List<String> options, String prefix) {
		if (prefix == null || prefix.isEmpty()) {
			return new ArrayList<>(options);
		}
		String lower = prefix.toLowerCase(Locale.ROOT);
		return options.stream()
				.filter(option -> option.toLowerCase(Locale.ROOT).startsWith(lower))
				.collect(Collectors.toList());
	}
}
