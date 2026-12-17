package net.tfminecraft.rpcharacters.injuries;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import net.tfminecraft.rpcharacters.Cache;
import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.loaders.TraitLoader;
import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.objects.trait.Trait;
import net.tfminecraft.rpcharacters.utils.RPTexts;
import net.tfminecraft.rpcharacters.utils.Texts;
import net.tfminecraft.rpcharacters.utils.TraitChangeService;
import net.tfminecraft.rpcharacters.enums.Status;

public final class RpInjureService {

	private static final Map<UUID, RpInjureSession> byAttacker = new ConcurrentHashMap<>();
	private static final Map<UUID, RpInjureSession> byTarget = new ConcurrentHashMap<>();

	private RpInjureService() {
	}

	public static boolean begin(Player attacker, Player target) {
		if (attacker == null || target == null) {
			return false;
		}
		String fail = validatePair(attacker, target, false);
		if (fail != null) {
			RPTexts.send(attacker, fail);
			return false;
		}
		if (byAttacker.containsKey(attacker.getUniqueId()) || byTarget.containsKey(attacker.getUniqueId())) {
			Texts.error(attacker, "injury.already-injury-request-progress");
			return false;
		}
		if (byAttacker.containsKey(target.getUniqueId()) || byTarget.containsKey(target.getUniqueId())) {
			Texts.error(attacker, "injury.target-has-request", "player", target.getName());
			return false;
		}

		RPCharacter character = PlayerManager.get(target).getActiveCharacter();
		List<Trait> available = listAvailableInjuries(character);
		if (available.isEmpty()) {
			Texts.error(attacker, "injury.no-injuries-left-receive", "character", character.getName());
			return false;
		}

		RpInjureSession session = new RpInjureSession(attacker.getUniqueId(), target.getUniqueId(),
				PlayerManager.get(attacker).getActiveCharacter().getId(), character.getId());
		byAttacker.put(session.attackerId, session);
		byTarget.put(session.targetId, session);
		RpInjureGui.openPicker(attacker, target, character);
		return true;
	}

	public static RpInjureSession getByAttacker(UUID attackerId) {
		return attackerId == null ? null : byAttacker.get(attackerId);
	}

	public static RpInjureSession getByTarget(UUID targetId) {
		return targetId == null ? null : byTarget.get(targetId);
	}

	public static RpInjureSession getInvolving(UUID playerId) {
		RpInjureSession session = getByAttacker(playerId);
		return session != null ? session : getByTarget(playerId);
	}

	public static void changePickerPage(Player attacker, int delta) {
		RpInjureSession session = getByAttacker(attacker.getUniqueId());
		if (session == null || session.phase != RpInjureSession.Phase.PICKING) {
			return;
		}
		Player target = Bukkit.getPlayer(session.targetId);
		if (target == null || !target.isOnline()) {
			cancel(session, attacker, Texts.errorText("injury.offline"));
			return;
		}
		String fail = validateSession(session, attacker, target, false);
		if (fail != null) {
			cancel(session, attacker, fail);
			return;
		}
		session.ignoreClose = true;
		session.pickerPage = RpInjureGui.openPicker(attacker, target,
				PlayerManager.get(target).getActiveCharacter(), (long) session.pickerPage + delta);
		Bukkit.getScheduler().runTask(RPCharacters.plugin, () -> session.ignoreClose = false);
	}

	public static void chooseInjury(Player attacker, String traitId) {
		RpInjureSession session = getByAttacker(attacker.getUniqueId());
		if (session == null || session.phase != RpInjureSession.Phase.PICKING) {
			return;
		}
		Player target = Bukkit.getPlayer(session.targetId);
		if (target == null || !target.isOnline()) {
			cancel(session, attacker, Texts.errorText("injury.offline"));
			return;
		}
		String fail = validateSession(session, attacker, target, false);
		if (fail != null) {
			cancel(session, attacker, fail);
			return;
		}
		RPCharacter character = PlayerManager.get(target).getActiveCharacter();
		Trait trait = TraitLoader.getByString(traitId);
		if (trait == null || !isAvailable(character, trait)) {
			Texts.error(attacker, "injury.cannot-apply-injury");
			return;
		}

		session.traitId = trait.getId();
		session.phase = RpInjureSession.Phase.AWAITING_ACCEPT;
		session.ignoreClose = true;
		attacker.closeInventory();
		Bukkit.getScheduler().runTask(RPCharacters.plugin, () -> session.ignoreClose = false);

		RpInjureGui.openAccept(target, attacker, trait);
		Texts.info(attacker, "injury.waiting-accept-decline", "player", target.getName());
		Texts.confirm(target, "injury.wants-injure-accept-decline", "player", attacker.getName());
		scheduleTimeout(session);
	}

	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public static void accept(Player target) {
		RpInjureSession session = getByTarget(target.getUniqueId());
		if (session == null || session.phase != RpInjureSession.Phase.AWAITING_ACCEPT) {
			return;
		}
		Player attacker = Bukkit.getPlayer(session.attackerId);
		if (attacker == null || !attacker.isOnline()) {
			finish(session);
			Texts.error(target, "injury.player-no-longer-online");
			return;
		}
		String fail = validateSession(session, attacker, target, true);
		if (fail != null) {
			notifyBoth(session, fail);
			finish(session);
			return;
		}

		RPCharacter character = PlayerManager.get(target).getActiveCharacter();
		Trait trait = TraitLoader.getByString(session.traitId);
		if (trait == null || !isAvailable(character, trait)) {
			notifyBoth(session, Texts.errorText("injury.injury-no-longer-applied"));
			finish(session);
			return;
		}

		InjuryLimits.give(target, character, trait);
		TraitChangeService.sendGainedMessage(target, trait);
		Texts.success(attacker, "injury.applied", "name", ChatColor.stripColor(trait.getName()), "character", character.getName(), "player", target.getName());
		Bukkit.getPluginManager().callEvent(new CharacterInjuredEvent(target, attacker, character, trait.getId()));
		finish(session);
	}

	public static void decline(Player target) {
		RpInjureSession session = getByTarget(target.getUniqueId());
		if (session == null) {
			return;
		}
		Player attacker = Bukkit.getPlayer(session.attackerId);
		if (attacker != null && attacker.isOnline()) {
			Texts.error(attacker, "injury.declined-injury", "player", target.getName());
		}
		Texts.info(target, "injury.you-declined");
		finish(session);
	}

	public static void cancelFromClose(Player player) {
		RpInjureSession session = getInvolving(player.getUniqueId());
		if (session == null || session.ignoreClose) {
			return;
		}
		if (session.phase == RpInjureSession.Phase.PICKING
				&& player.getUniqueId().equals(session.attackerId)) {
			cancel(session, player, null);
			return;
		}
		if (session.phase == RpInjureSession.Phase.AWAITING_ACCEPT
				&& player.getUniqueId().equals(session.targetId)) {
			decline(player);
		}
	}

	public static void cancelInvolving(Player player, String reason) {
		RpInjureSession session = getInvolving(player.getUniqueId());
		if (session != null) {
			cancel(session, player, reason);
		}
	}

	/** Injuries the picker shows: the ones the character has, and the ones that still fit a body part. */
	public static List<Trait> listPickerInjuries(RPCharacter character) {
		List<Trait> out = new ArrayList<>();
		List<String> owned = InjuryLimits.ownedIds(character);
		for (Trait trait : TraitLoader.get()) {
			if (trait == null || trait.getTraitData() == null || !trait.getTraitData().isInjuryKey()
					|| trait.getTraitData().isHidden()) {
				continue;
			}
			if (!owned.contains(trait.getId().toLowerCase(Locale.ROOT))
					&& !InjuryLimits.canReceive(owned, trait.getId())) {
				continue;
			}
			out.add(trait);
		}
		return out;
	}

	public static boolean isOwned(RPCharacter character, Trait trait) {
		return trait != null && InjuryLimits.ownedIds(character).contains(trait.getId().toLowerCase(Locale.ROOT));
	}

	public static boolean isAvailable(RPCharacter character, Trait trait) {
		if (character == null || trait == null || trait.getTraitData() == null
				|| !trait.getTraitData().isInjuryKey()) {
			return false;
		}
		return InjuryLimits.canReceive(InjuryLimits.ownedIds(character), trait.getId());
	}

	private static List<Trait> listAvailableInjuries(RPCharacter character) {
		List<Trait> out = new ArrayList<>();
		for (Trait trait : listPickerInjuries(character)) {
			if (!isOwned(character, trait)) {
				out.add(trait);
			}
		}
		return out;
	}

	private static String validatePair(Player attacker, Player target, boolean forAccept) {
		if (attacker.getUniqueId().equals(target.getUniqueId())) {
			return Texts.errorText("injury.cannot-self");
		}
		if (!attacker.hasPermission("rpchar.injure")) {
			return Texts.errorText("injury.cannot-now");
		}
		PlayerData attackerData = PlayerManager.get(attacker);
		if (attackerData == null || !attackerData.hasActiveCharacter()
				|| !attackerData.getActiveCharacter().getStatus().equals(Status.ALIVE)) {
			return Texts.errorText("injury.need-character");
		}
		PlayerData targetData = PlayerManager.get(target);
		if (targetData == null || !targetData.hasActiveCharacter()
				|| !targetData.getActiveCharacter().getStatus().equals(Status.ALIVE)) {
			return Texts.errorText("injury.no-character", "player", target.getName());
		}
		if (attacker.getWorld() == null || target.getWorld() == null
				|| !attacker.getWorld().equals(target.getWorld())) {
			return Texts.errorText("injury.other-world");
		}
		double range = Cache.rpInjureRange;
		if (attacker.getLocation().distance(target.getLocation()) > range) {
			return forAccept
					? Texts.errorText("injury.too-far-now")
					: Texts.errorText("injury.too-far", "blocks", formatRange(range));
		}
		return null;
	}

	private static String validateSession(RpInjureSession session, Player attacker, Player target,
			boolean forAccept) {
		String fail = validatePair(attacker, target, forAccept);
		if (fail != null) {
			return fail;
		}
		if (!session.attackerCharacterId.equals(PlayerManager.get(attacker).getActiveCharacter().getId())
				|| !session.targetCharacterId.equals(PlayerManager.get(target).getActiveCharacter().getId())) {
			return Texts.errorText("injury.character-changed");
		}
		return null;
	}

	private static String formatRange(double range) {
		if (Math.abs(range - Math.rint(range)) < 0.001) {
			return String.valueOf((int) Math.rint(range));
		}
		return String.valueOf(range);
	}

	private static void scheduleTimeout(RpInjureSession session) {
		cancelTimeout(session);
		int seconds = Cache.rpInjureTimeoutSeconds;
		session.timeoutTask = Bukkit.getScheduler().runTaskLater(RPCharacters.plugin, () -> {
			if (getByAttacker(session.attackerId) != session) {
				return;
			}
			Player attacker = Bukkit.getPlayer(session.attackerId);
			Player target = Bukkit.getPlayer(session.targetId);
			if (attacker != null && attacker.isOnline()) {
				Texts.error(attacker, "injury.injury-request-timed-out");
			}
			if (target != null && target.isOnline()) {
				Texts.info(target, "injury.request-timed-out");
			}
			finish(session);
		}, seconds * 20L);
	}

	private static void cancelTimeout(RpInjureSession session) {
		if (session.timeoutTask != null) {
			session.timeoutTask.cancel();
			session.timeoutTask = null;
		}
	}

	private static void cancel(RpInjureSession session, Player actor, String reason) {
		if (reason != null && actor != null) {
			RPTexts.send(actor, reason);
		}
		Player other = otherPlayer(session, actor);
		if (other != null && other.isOnline() && session.phase == RpInjureSession.Phase.AWAITING_ACCEPT) {
			Texts.info(other, "injury.injury-request-cancelled");
		}
		finish(session);
	}

	private static Player otherPlayer(RpInjureSession session, Player actor) {
		UUID otherId = actor.getUniqueId().equals(session.attackerId) ? session.targetId : session.attackerId;
		return Bukkit.getPlayer(otherId);
	}

	private static void notifyBoth(RpInjureSession session, String message) {
		Player attacker = Bukkit.getPlayer(session.attackerId);
		Player target = Bukkit.getPlayer(session.targetId);
		if (attacker != null && attacker.isOnline()) {
			RPTexts.send(attacker, message);
		}
		if (target != null && target.isOnline()) {
			RPTexts.send(target, message);
		}
	}

	private static void finish(RpInjureSession session) {
		cancelTimeout(session);
		byAttacker.remove(session.attackerId, session);
		byTarget.remove(session.targetId, session);
		session.ignoreClose = true;
		closeIfOurs(Bukkit.getPlayer(session.attackerId));
		closeIfOurs(Bukkit.getPlayer(session.targetId));
	}

	private static void closeIfOurs(Player player) {
		if (player == null || !player.isOnline()) {
			return;
		}
		if (player.getOpenInventory().getTopInventory().getHolder() instanceof RpInjureGui.Holder) {
			player.closeInventory();
		}
	}

	static final class RpInjureSession {
		enum Phase {
			PICKING,
			AWAITING_ACCEPT
		}

		final UUID attackerId;
		final UUID targetId;
		final String attackerCharacterId;
		final String targetCharacterId;
		int pickerPage;
		Phase phase = Phase.PICKING;
		String traitId;
		boolean ignoreClose;
		BukkitTask timeoutTask;

		RpInjureSession(UUID attackerId, UUID targetId, String attackerCharacterId, String targetCharacterId) {
			this.attackerId = attackerId;
			this.targetId = targetId;
			this.attackerCharacterId = attackerCharacterId;
			this.targetCharacterId = targetCharacterId;
		}
	}
}
