package net.tfminecraft.rpcharacters.wipe;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongSupplier;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;

import net.tfminecraft.rpcharacters.Permissions;
import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.utils.Texts;
import net.tfminecraft.rpcharacters.api.GatewayClient;
import net.tfminecraft.rpcharacters.api.ProvinceSystemClient;

/**
 * {@code /rpcharacter wipe website [confirm]}. Admin only, console allowed.
 * The first call arms a confirm for that sender; the confirm expires after 30s.
 */
public final class WipeCommand {

	private static final String WEBSITE = "website";
	private static final long CONFIRM_TTL_MS = 30_000L;

	private record Confirmation(String realm, long expiresAtMs) {}
	/** A confirmation authorizes only the realm shown to this sender. */
	private static final Map<String, Confirmation> PENDING = new HashMap<>();

	private WipeCommand() {}

	public static boolean handle(CommandSender sender, String[] args) {
		return handle(sender, args, System::currentTimeMillis);
	}

	static boolean handle(CommandSender sender, String[] args, LongSupplier clock) {
		if (!Permissions.isAdmin(sender)) {
			Texts.noPermission(sender);
			return true;
		}
		if (args.length < 2 || !WEBSITE.equalsIgnoreCase(args[1])) {
			Texts.usage(sender, "wipe.usage");
			return true;
		}
		if (args.length == 2) {
			return prelude(sender, clock);
		}
		if (args.length != 3 || !args[2].equalsIgnoreCase("confirm")) {
			Texts.usage(sender, "wipe.usage");
			return true;
		}
		String confirmedRealm = takeConfirm(sender, clock);
		if (confirmedRealm == null) {
			return true;
		}
		return wipeWebsite(sender, confirmedRealm);
	}

	private static boolean prelude(CommandSender sender, LongSupplier clock) {
		String realm = GatewayClient.realmId();
		if (realm == null) {
			Texts.error(sender, "wipe.could-not-read-realm");
			return true;
		}
		Texts.staff(sender, "wipe.website-wipe-target-realm", "realm", realm);
		Texts.warning(sender, "wipe.deletes-every-website-character");
		PENDING.put(key(sender), new Confirmation(realm, clock.getAsLong() + CONFIRM_TTL_MS));
		Texts.confirm(sender, "wipe.type-rpcharacter-wipe-website");
		return true;
	}

	/** The realm this sender armed, only while the confirmation remains valid. */
	private static String takeConfirm(CommandSender sender, LongSupplier clock) {
		Confirmation confirmation = PENDING.remove(key(sender));
		if (confirmation == null) {
			Texts.error(sender, "wipe.nothing-confirm");
			return null;
		}
		if (clock.getAsLong() > confirmation.expiresAtMs()) {
			Texts.error(sender, "wipe.confirm-expired-run-wipe");
			return null;
		}
		return confirmation.realm();
	}

	private static boolean wipeWebsite(CommandSender sender, String confirmedRealm) {
		String realm = GatewayClient.realmId();
		if (realm == null) {
			Texts.error(sender, "wipe.could-not-read-realm");
			return true;
		}
		if (!realm.equals(confirmedRealm)) {
			Texts.error(sender, "wipe.realm-changed-since-confirmation");
			return true;
		}
		Texts.staff(sender, "wipe.wiping-website-character-data", "realm", realm);
		Bukkit.getScheduler().runTaskAsynchronously(RPCharacters.plugin, () -> {
			ProvinceSystemClient.RealmWipeResult result =
					ProvinceSystemClient.wipeRealmCharacterData(realm);
			Bukkit.getScheduler().runTask(RPCharacters.plugin, () -> {
				if (!result.ok) {
					Texts.error(sender, "wipe.website-wipe-failed", "error", result.error);
					RPCharacters.plugin.getLogger().warning(
						"[wipe] website wipe failed for realm " + realm + ": " + result.error
					);
					return;
				}
				Texts.staff(sender, "wipe.wiped-website-character-data", "realm_id", result.realmId);
				Texts.staff(sender, "wipe.removed-row-s-skin", "total", result.total, "pngs_deleted", result.pngsDeleted);
			});
		});
		return true;
	}

	private static String key(CommandSender sender) {
		return sender.getName().toLowerCase(Locale.ROOT);
	}
}
