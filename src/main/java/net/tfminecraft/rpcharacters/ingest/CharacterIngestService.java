package net.tfminecraft.rpcharacters.ingest;

import java.time.Instant;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.logging.Level;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;

import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.api.ProvinceSystemClient;
import net.tfminecraft.rpcharacters.calendar.AgeCalculator;
import net.tfminecraft.rpcharacters.calendar.FantasyCalendar;
import net.tfminecraft.rpcharacters.creation.CreationRules;
import net.tfminecraft.rpcharacters.creation.Stage;
import net.tfminecraft.rpcharacters.database.Database;
import net.tfminecraft.rpcharacters.loaders.RaceLoader;
import net.tfminecraft.rpcharacters.loaders.StageLoader;
import net.tfminecraft.rpcharacters.loaders.TraitLoader;
import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.utils.ProstheticTraitRules;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.objects.races.Race;
import net.tfminecraft.rpcharacters.objects.trait.Trait;
import net.tfminecraft.rpcharacters.enums.Status;
import net.tfminecraft.rpcharacters.identity.NameColour;
import net.tfminecraft.rpcharacters.persona.CharacterSlotService;
import net.tfminecraft.rpcharacters.persona.OfflinePermissions;

/**
 * Pull pending web creates from ProvinceSystem and persist into RPCharacters data.
 */
public final class CharacterIngestService {

	private static final Database DB = new Database();
	/** Minimum gap between non-forced pending pulls (join / reload / timer). */
	private static final long PULL_COOLDOWN_MS = 15_000L;
	private static final long PERIODIC_PULL_TICKS = 20L * 15L;

	private static final AtomicLong lastPullAtMs = new AtomicLong(0L);
	private static volatile BukkitTask periodicTask;

	private CharacterIngestService() {}

	/**
	 * Pull if the 15s cooldown has elapsed. Used by join, reload, and the timer.
	 */
	public static void tryPullAsync(JavaPlugin plugin) {
		if (plugin == null) {
			return;
		}
		if (!claimPullWindow()) {
			return;
		}
		pullAsync(plugin);
	}

	/**
	 * Always pull (admin {@code /rpcharacter pending sync}). Updates cooldown stamp.
	 */
	public static void forcePullAsync(JavaPlugin plugin) {
		if (plugin == null) {
			return;
		}
		lastPullAtMs.set(System.currentTimeMillis());
		pullAsync(plugin);
	}

	/**
	 * Per-player pull respecting the same global cooldown; always pushes roster after
	 * (or immediately if the pull is skipped).
	 */
	public static void tryPullForPlayerAsync(JavaPlugin plugin, UUID playerUuid) {
		if (plugin == null || playerUuid == null) {
			return;
		}
		if (!claimPullWindow()) {
			RosterSyncService.pushRosterAsync(playerUuid);
			return;
		}
		pullForPlayerAsync(plugin, playerUuid);
	}

	private static boolean claimPullWindow() {
		long now = System.currentTimeMillis();
		long previous = lastPullAtMs.get();
		return now - previous >= PULL_COOLDOWN_MS && lastPullAtMs.compareAndSet(previous, now);
	}

	public static void startPeriodicPull(JavaPlugin plugin) {
		if (plugin == null) {
			return;
		}
		stopPeriodicPull();
		periodicTask = Bukkit.getScheduler().runTaskTimerAsynchronously(
			plugin,
			() -> tryPullAsync(plugin),
			PERIODIC_PULL_TICKS,
			PERIODIC_PULL_TICKS
		);
	}

	public static void stopPeriodicPull() {
		BukkitTask task = periodicTask;
		periodicTask = null;
		if (task != null) {
			task.cancel();
		}
	}

	public static void pullAsync(JavaPlugin plugin) {
		if (plugin == null) {
			return;
		}
		Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
			ProvinceSystemClient.SimpleResult pending = ProvinceSystemClient.fetchPendingCreates();
			if (!pending.ok) {
				plugin.getLogger().warning("[character-ingest] pending fetch failed: " + pending.error);
			} else {
				List<JSONObject> creates = ProvinceSystemClient.parsePendingCreates(pending.body);
				if (!creates.isEmpty()) {
					List<JSONObject> results = applyAllOnMain(plugin, creates, offlineSlotLimits(creates));
					if (!results.isEmpty()) {
						ProvinceSystemClient.SimpleResult ack = ProvinceSystemClient.ackCreates(buildAckJson(results));
						if (!ack.ok) {
							plugin.getLogger().warning("[character-ingest] ack failed: " + ack.error);
						} else {
							plugin.getLogger().info("[character-ingest] processed " + results.size() + " pending create(s)");
						}
					}
				}
			}
			KitCustomiseIngestService.pullNow(plugin);
		});
	}

	public static void pullForPlayerAsync(JavaPlugin plugin, UUID playerUuid) {
		if (plugin == null || playerUuid == null) {
			return;
		}
		Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
			ProvinceSystemClient.SimpleResult pending = ProvinceSystemClient.fetchPendingCreates();
			if (!pending.ok) {
				plugin.getLogger().warning("[character-ingest] pending fetch failed: " + pending.error);
				RosterSyncService.pushRosterAsync(playerUuid);
				return;
			}
			List<JSONObject> mine = new ArrayList<>();
			for (JSONObject row : ProvinceSystemClient.parsePendingCreates(pending.body)) {
				String uuid = stringOf(row.get("player_uuid"));
				if (playerUuid.toString().equalsIgnoreCase(uuid)) {
					mine.add(row);
				}
			}
			List<JSONObject> results = applyAllOnMain(plugin, mine, offlineSlotLimits(mine));
			if (!results.isEmpty()) {
				ProvinceSystemClient.ackCreates(buildAckJson(results));
			}
			KitCustomiseIngestService.pullNow(plugin);
			RosterSyncService.pushRosterAsync(playerUuid);
		});
	}

	/**
	 * Rank slot limits for owners who are offline, read from LuckPerms before the main-thread
	 * apply. Owners whose permissions could not be read are left out and retried later.
	 */
	private static Map<UUID, Integer> offlineSlotLimits(List<JSONObject> creates) {
		Map<UUID, Integer> limits = new HashMap<>();
		Set<UUID> seen = new HashSet<>();
		for (JSONObject row : creates) {
			UUID owner = uuidOf(row.get("player_uuid"));
			if (owner == null || !seen.add(owner) || Bukkit.getPlayer(owner) != null) {
				continue;
			}
			Predicate<String> permissions = OfflinePermissions.load(owner);
			if (permissions != null) {
				limits.put(owner, CharacterSlotService.getMaxAliveCharactersOffline(permissions));
			}
		}
		return limits;
	}

	private static List<JSONObject> applyAllOnMain(JavaPlugin plugin, List<JSONObject> creates,
			Map<UUID, Integer> offlineLimits) {
		if (creates == null || creates.isEmpty()) {
			return List.of();
		}
		AtomicReference<List<JSONObject>> ref = new AtomicReference<>(List.of());
		CountDownLatch latch = new CountDownLatch(1);
		AtomicBoolean queued = new AtomicBoolean(true);
		Bukkit.getScheduler().runTask(plugin, () -> {
			if (!queued.compareAndSet(true, false)) return;
			try {
				List<JSONObject> results = new ArrayList<>();
				for (JSONObject row : creates) {
					JSONObject result = applyOne(row, offlineLimits);
					if (result != null) {
						results.add(result);
					}
				}
				ref.set(results);
			} finally {
				latch.countDown();
			}
		});
		try {
			latch.await(30, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} finally {
			// Cancel work still queued when its waiting caller has abandoned it.
			queued.set(false);
		}
		return ref.get();
	}

	/** The ack row for one create, or null to leave it pending for a later pull. */
	@SuppressWarnings("unchecked")
	private static JSONObject applyOne(JSONObject row, Map<UUID, Integer> offlineLimits) {
		JSONObject result = new JSONObject();
		String createId = stringOf(row.get("id"));
		result.put("id", createId);
		try {
			String playerUuidStr = stringOf(row.get("player_uuid"));
			UUID playerUuid = UUID.fromString(playerUuidStr);
			Object payloadObj = row.get("payload");
			if (!(payloadObj instanceof JSONObject)) {
				result.put("ok", false);
				result.put("error", "missing payload");
				return result;
			}
			JSONObject payload = (JSONObject) payloadObj;
			ApplyOutcome outcome = applyPayload(playerUuid, createId, payload, offlineLimits.get(playerUuid));
			if (outcome.retry) {
				RPCharacters.plugin.getLogger().info("[character-ingest] could not read permissions for "
						+ playerUuid + "; create " + createId + " stays pending");
				return null;
			}
			if (outcome.ok) {
				result.put("ok", true);
				result.put("character_id", outcome.characterId);
				RosterSyncService.pushRosterAsync(playerUuid);
			} else {
				result.put("ok", false);
				// A hidden text in messages.yml must not leave the website without a reason.
				result.put("error", outcome.error.isBlank() ? "character refused" : outcome.error);
			}
		} catch (Exception e) {
			result.put("ok", false);
			result.put("error", e.getMessage() != null ? e.getMessage() : "apply failed");
		}
		return result;
	}

	private static ApplyOutcome applyPayload(UUID playerUuid, String createId, JSONObject payload,
			Integer offlineSlotLimit) {
		Player online = Bukkit.getPlayer(playerUuid);
		PlayerData pd;
		boolean inManager = false;

		if (online != null && PlayerManager.exists(online)) {
			pd = PlayerManager.get(online);
			inManager = true;
		} else {
			pd = DB.loadPlayerData(playerUuid);
		}

		if (pd == null) {
			return ApplyOutcome.fail("could not load player data");
		}

		for (RPCharacter existing : pd.getCharacters()) {
			if (existing.getId() != null && existing.getId().equalsIgnoreCase(createId)) {
				return ApplyOutcome.ok(createId);
			}
		}

		if (online != null) {
			if (!CharacterSlotService.hasFreeSlot(online, pd)) {
				return ApplyOutcome.fail("no free character slot");
			}
		} else if (offlineSlotLimit == null) {
			return ApplyOutcome.RETRY;
		} else if (pd.getCharacters(Status.ALIVE).size() >= offlineSlotLimit) {
			return ApplyOutcome.fail("no free character slot");
		}


		String name = stringOf(payload.get("name"));
		String raceId = stringOf(payload.get("race_id"));
		String classId = stringOf(payload.get("class_id"));
		String gender = stringOf(payload.get("gender"));
		String description = stringOf(payload.get("description"));
		int age;
		try {
			age = ((Number) payload.get("age")).intValue();
		} catch (Exception e) {
			return ApplyOutcome.fail("invalid age");
		}

		Race race = RaceLoader.getByString(raceId);
		if (race == null) {
			return ApplyOutcome.fail("unknown race: " + raceId);
		}

		List<Trait> traits = new ArrayList<>();
		JSONArray allTraits = (JSONArray) payload.get("all_traits");
		if (allTraits == null) {
			allTraits = (JSONArray) payload.get("traits");
		}
		if (allTraits != null) {
			for (Object o : allTraits) {
				Trait t = TraitLoader.getByString(String.valueOf(o));
				if (t == null) {
					return ApplyOutcome.fail("unknown trait: " + o);
				}
				traits.add(t);
			}
		}

		List<String> clues = new ArrayList<>();
		JSONArray clueArr = (JSONArray) payload.get("clues");
		if (clueArr != null) {
			for (Object o : clueArr) {
				clues.add(String.valueOf(o));
			}
		}

		RPCharacter character = new RPCharacter(
			online,
			createId,
			name,
			false,
			Status.ALIVE,
			race,
			traits,
			classId,
			clues
		);
		character.setGender(gender);
		character.setPersonaDescription(description);
		// Blank, "same" or the real name again means no alias: the real name shows, as it does in game.
		String alias = stringOf(payload.get("alias"));
		if (!alias.isEmpty() && !alias.equalsIgnoreCase(name) && !alias.equalsIgnoreCase(CreationRules.SAME_AS_NAME)) {
			// Checked before storing: setAlias strips colour codes, so "§c" would otherwise pass as no alias.
			String aliasError = CreationRules.aliasError(alias);
			if (aliasError != null) {
				return ApplyOutcome.fail(aliasError);
			}
			character.setAlias(alias);
		}
		List<String> nameColours = new ArrayList<>();
		Object coloursRaw = payload.get("name_colours");
		if (coloursRaw instanceof JSONArray colourArr) {
			for (Object entry : colourArr) {
				if (entry != null) {
					String code = entry.toString().trim();
					if (!code.isEmpty()) {
						nameColours.add(code);
					}
				}
			}
		}
		if (!nameColours.isEmpty()) {
			character.setNameColour(NameColour.of(nameColours));
		}
		String birthday = stringOf(payload.get("birthday"));
		if (birthday.isBlank() || FantasyCalendar.fromIso(birthday) == null) {
			String salt = stringOf(payload.get("client_request_id"));
			if (salt.isBlank()) {
				salt = createId;
			}
			birthday = AgeCalculator.birthdayFromAge(
				age, FantasyCalendar.getCurrentDate(), salt
			);
		}
		character.setBirthday(birthday);
		character.setCreatedAtEpochSeconds((int) Instant.now().getEpochSecond());
		ProstheticTraitRules.stripReplacedInjuries(character);
		character.ensureTraitStateDefaults();
		character.update();

		String sheetError = sheetError(character, pd, age, description, clues);
		if (sheetError != null) {
			return ApplyOutcome.fail(sheetError);
		}

		Path ownerDirectory = Path.of("plugins/RPCharacters/data/characterdata", pd.getUniqueId().toString())
				.toAbsolutePath().normalize();
		Path characterFile = ownerDirectory.resolve(createId + ".json").normalize();
		if (!ownerDirectory.equals(characterFile.getParent())) {
			return ApplyOutcome.fail("invalid character id");
		}
		// An unrecognized existing file may contain recoverable data. Never overwrite it or
		// treat it as a file owned by this create's rollback.
		if (Files.exists(characterFile, LinkOption.NOFOLLOW_LINKS)) {
			return ApplyOutcome.fail("character file already exists");
		}

		Boolean previousEighteen = pd.isEighteen();
		Object eighteenRaw = payload.get("eighteen");
		if (eighteenRaw instanceof Boolean) {
			pd.setEighteen((Boolean) eighteenRaw);
		}

		net.tfminecraft.rpcharacters.creation.StageRevisions.stampCurrent(
			character, net.tfminecraft.rpcharacters.loaders.StageLoader.oList);
		pd.addCharacter(character);
		net.tfminecraft.rpcharacters.kit.KitService.onCharacterCreated(online, pd, character);
		if (!DB.trySavePlayer(pd)) {
			pd.getCharacters().remove(character);
			pd.setEighteen(previousEighteen);
			try {
				Files.deleteIfExists(characterFile);
			} catch (IOException rollbackFailure) {
				RPCharacters.plugin.getLogger().log(Level.SEVERE,
						"Could not remove uncommitted character file " + characterFile, rollbackFailure);
			}
			net.tfminecraft.rpcharacters.mail.MailRecipientDirectory.remove(createId);
			net.tfminecraft.rpcharacters.playtime.CharacterPlaytimeDirectory.remove(pd.getUniqueId(), createId);
			net.tfminecraft.rpcharacters.identity.CharacterIdentityService.removed(pd.getUniqueId(), createId);
			return ApplyOutcome.fail("could not save player data");
		}

		net.tfminecraft.rpcharacters.lifecycle.CharacterLifecycle.fireCreated(online, pd.getUniqueId(), character);

		if (online != null && RPCharacters.getCharacterBodies() != null) {
			RPCharacters.getCharacterBodies().rosterChanged(pd);
		} else if (online != null && !pd.hasActiveCharacter()) {
			// The character is saved: a failed activation disconnects the player but the create still succeeded.
			net.tfminecraft.rpcharacters.lifecycle.CharacterTransitions.switchAfterCommit(pd, character);
			net.tfminecraft.rpcharacters.wardrobe.WardrobeService.refreshActiveAsync(online);
		}

		if (inManager && online != null) {
			RPCharacters.getPlayerManager().savePlayer(online);
			RPCharacters.getPlayerManager().reevaluateFreeze(online);
		} else {
			DB.savePlayer(pd);
		}

		return ApplyOutcome.ok(createId);
	}

	/** The in-game creation rules, so a web create cannot hold anything the game would refuse. */
	private static String sheetError(RPCharacter character, PlayerData pd, int age, String description,
			List<String> clues) {
		List<Stage> stages = StageLoader.oList;
		List<Supplier<String>> checks = List.of(
			() -> CreationRules.nameError(character.getName()),
			() -> CreationRules.aliasError(character.getAlias()),
			() -> CreationRules.raceError(character.getRace(), stages),
			() -> CreationRules.ageError(age, character.getRace()),
			() -> CreationRules.birthdayError(character, character.getBirthday()),
			() -> CreationRules.classError(character.getMMOClass()),
			() -> CreationRules.descriptionError(description),
			() -> CreationRules.traitsError(character, pd, stages),
			() -> CreationRules.cluesError(clues, character.getCluesNeeded())
		);
		for (Supplier<String> check : checks) {
			String error = check.get();
			if (error != null) {
				return error;
			}
		}
		return null;
	}

	private static UUID uuidOf(Object value) {
		try {
			return UUID.fromString(stringOf(value));
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	@SuppressWarnings("unchecked")
	private static String buildAckJson(List<JSONObject> results) {
		JSONObject root = new JSONObject();
		JSONArray arr = new JSONArray();
		arr.addAll(results);
		root.put("results", arr);
		return root.toJSONString();
	}

	private static String stringOf(Object value) {
		return value == null ? "" : String.valueOf(value).trim();
	}

	private static final class ApplyOutcome {
		/** Not applied or rejected; left pending for a later pull. */
		static final ApplyOutcome RETRY = new ApplyOutcome(false, null, null, true);

		final boolean ok;
		final String characterId;
		final String error;
		final boolean retry;

		private ApplyOutcome(boolean ok, String characterId, String error, boolean retry) {
			this.ok = ok;
			this.characterId = characterId;
			this.error = error;
			this.retry = retry;
		}

		static ApplyOutcome ok(String characterId) {
			return new ApplyOutcome(true, characterId, null, false);
		}

		static ApplyOutcome fail(String error) {
			return new ApplyOutcome(false, null, error, false);
		}
	}
}
