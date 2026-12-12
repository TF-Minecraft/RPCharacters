package net.tfminecraft.rpcharacters.grave;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.body.CharacterBodies;
import net.tfminecraft.rpcharacters.permadeath.PermakillCause;

/**
 * Tracks non-PvP graves across the boundary between {@code PlayerDeathEvent} and character
 * permadeath so a PvE permakill grave snapshots the dead character's faction and guild before
 * SimpleFactions removes the character on {@code CharacterDeathEvent}.
 */
public final class PvePermakillGraves {

	record Affiliation(String factionId, String guildId) {
		static final Affiliation NONE = new Affiliation(null, null);

		boolean isEmpty() {
			return isBlank(factionId) && isBlank(guildId);
		}

		boolean matches(String otherFactionId, String otherGuildId) {
			return (!isBlank(factionId) && factionId.equalsIgnoreCase(otherFactionId))
					|| (!isBlank(guildId) && guildId.equalsIgnoreCase(otherGuildId));
		}
	}

	private record PendingPermakill(UUID characterId, Affiliation affiliation) {}

	private static final Map<UUID, UUID> awaitingDeathOutcome = new ConcurrentHashMap<>();
	private static final Map<UUID, PendingPermakill> pendingEntityDeath = new ConcurrentHashMap<>();

	static Function<UUID, Affiliation> characterAffiliation = PvePermakillGraves::simpleFactionsForCharacter;
	static Function<Player, Affiliation> playerAffiliation = PvePermakillGraves::simpleFactionsForPlayer;

	private PvePermakillGraves() {}

	/** Remembers a non-PvP grave spawned at HIGHEST so a MONITOR permakill can mark it. */
	static void rememberPveGrave(UUID victimId, UUID graveId) {
		if (victimId != null && graveId != null) {
			awaitingDeathOutcome.put(victimId, graveId);
		}
	}

	/**
	 * Applies a pending non-PvP permakill (where {@code CharacterTransitions.kill} ran before
	 * {@code scheduleEntityDeath} triggered {@code PlayerDeathEvent}) onto the newly spawned grave.
	 */
	static boolean applyPending(UUID victimId, Grave grave) {
		if (victimId == null || grave == null) {
			return false;
		}
		PendingPermakill pending = pendingEntityDeath.remove(victimId);
		if (pending == null || grave.isKillerOnly() || grave.getKiller() != null) {
			return false;
		}
		if (!matchesCharacter(grave, pending.characterId())) {
			return false;
		}
		mark(grave, pending.affiliation());
		grave.flush();
		return true;
	}

	/**
	 * Called after a character is durably saved as dead and before {@code CharacterDeathEvent}
	 * fires, while SimpleFactions still knows the character's faction and guild.
	 */
	public static void onPermakill(Player player, UUID characterId, PermakillCause cause, Player killer,
			boolean wasActive) {
		if (player == null || killer != null || cause == PermakillCause.STRIKES) {
			return;
		}
		UUID playerId = player.getUniqueId();
		Affiliation affiliation = lookupCharacter(characterId, player);
		UUID graveId = awaitingDeathOutcome.remove(playerId);
		if (graveId != null) {
			Grave grave = GraveManager.get().getById(graveId);
			if (grave != null && !grave.isKillerOnly() && grave.getKiller() == null
					&& matchesCharacter(grave, characterId)) {
				mark(grave, affiliation);
				grave.flush();
			}
			return;
		}
		if (wasActive && !player.isDead()) {
			pendingEntityDeath.put(playerId, new PendingPermakill(characterId, affiliation));
		}
	}

	static void forget(UUID victimId) {
		if (victimId == null) {
			return;
		}
		awaitingDeathOutcome.remove(victimId);
		pendingEntityDeath.remove(victimId);
	}

	static void clearAll() {
		awaitingDeathOutcome.clear();
		pendingEntityDeath.clear();
	}

	static boolean isAlly(Player viewer, Grave grave) {
		if (viewer == null || grave == null || !grave.isPvePermakill() || grave.isKillerOnly()
				|| grave.getKiller() != null) {
			return false;
		}
		String factionId = grave.getOwnerFactionId();
		String guildId = grave.getOwnerGuildId();
		if (isBlank(factionId) && isBlank(guildId)) {
			return false;
		}
		CharacterBodies bodies = RPCharacters.getCharacterBodies();
		if (bodies != null && (bodies.isSelecting(viewer) || bodies.isApplying(viewer))) {
			return false;
		}
		Affiliation viewerAffiliation = playerAffiliation.apply(viewer);
		return viewerAffiliation != null && viewerAffiliation.matches(factionId, guildId);
	}

	private static void mark(Grave grave, Affiliation affiliation) {
		grave.setPvePermakill(true);
		if (affiliation != null) {
			grave.setOwnerFactionId(affiliation.factionId());
			grave.setOwnerGuildId(affiliation.guildId());
		}
	}

	private static boolean matchesCharacter(Grave grave, UUID characterId) {
		UUID graveCharacter = grave.getCharacterOwner();
		if (graveCharacter == null || characterId == null) {
			return true;
		}
		return characterId.equals(graveCharacter);
	}

	private static Affiliation lookupCharacter(UUID characterId, Player player) {
		if (characterId != null) {
			Affiliation byCharacter = characterAffiliation.apply(characterId);
			if (byCharacter != null && !byCharacter.isEmpty()) {
				return byCharacter;
			}
		}
		if (player != null) {
			Affiliation byPlayer = playerAffiliation.apply(player);
			if (byPlayer != null) {
				return byPlayer;
			}
		}
		return Affiliation.NONE;
	}

	static Affiliation simpleFactionsForCharacter(UUID characterId) {
		if (characterId == null || !isSimpleFactionsEnabled()) {
			return Affiliation.NONE;
		}
		try {
			return SimpleFactionsLookup.forCharacter(characterId);
		} catch (LinkageError | RuntimeException ignored) {
			return Affiliation.NONE;
		}
	}

	static Affiliation simpleFactionsForPlayer(Player player) {
		if (player == null || !isSimpleFactionsEnabled()) {
			return Affiliation.NONE;
		}
		try {
			return SimpleFactionsLookup.forPlayer(player);
		} catch (LinkageError | RuntimeException ignored) {
			return Affiliation.NONE;
		}
	}

	private static boolean isSimpleFactionsEnabled() {
		return Bukkit.getServer() != null
				&& Bukkit.getPluginManager() != null
				&& Bukkit.getPluginManager().isPluginEnabled("SimpleFactions");
	}

	private static boolean isBlank(String value) {
		return value == null || value.isBlank();
	}

	private static String normalize(String value) {
		if (value == null) {
			return null;
		}
		String trimmed = value.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}

	/** Keeps SimpleFactions types isolated so grave rules load without SimpleFactions installed. */
	private static final class SimpleFactionsLookup {
		private SimpleFactionsLookup() {}

		static Affiliation forCharacter(UUID characterId) {
			if (!net.tfminecraft.simplefactions.api.SimpleFactionsApi.ready()) {
				return Affiliation.NONE;
			}
			net.tfminecraft.simplefactions.objects.Faction faction =
					net.tfminecraft.simplefactions.managers.FactionManager.getByMember(characterId);
			net.tfminecraft.simplefactions.guild.Guild guild =
					net.tfminecraft.simplefactions.managers.FactionManager.getGuildByMember(characterId);
			if (faction == null && guild != null) {
				faction = guild.getFaction();
			}
			return new Affiliation(
					faction != null ? normalize(faction.getId()) : null,
					guild != null ? normalize(guild.getId()) : null);
		}

		static Affiliation forPlayer(Player player) {
			if (!net.tfminecraft.simplefactions.api.SimpleFactionsApi.ready()) {
				return Affiliation.NONE;
			}
			net.tfminecraft.simplefactions.objects.Faction faction =
					net.tfminecraft.simplefactions.managers.FactionManager.getByMember(player);
			net.tfminecraft.simplefactions.guild.Guild guild =
					net.tfminecraft.simplefactions.managers.FactionManager.getGuildByMember(player);
			if (faction == null && guild != null) {
				faction = guild.getFaction();
			}
			return new Affiliation(
					faction != null ? normalize(faction.getId()) : null,
					guild != null ? normalize(guild.getId()) : null);
		}
	}
}
