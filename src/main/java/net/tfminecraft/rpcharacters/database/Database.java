package net.tfminecraft.rpcharacters.database;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.TreeMap;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.tfminecraft.rpcharacters.loaders.RaceLoader;
import net.tfminecraft.rpcharacters.loaders.TraitLoader;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.objects.TraitInstanceState;
import net.tfminecraft.rpcharacters.objects.races.Race;
import net.tfminecraft.rpcharacters.objects.trait.Trait;
import net.tfminecraft.rpcharacters.identity.NameColour;
import net.tfminecraft.rpcharacters.persona.PermissionGroupService;
import net.tfminecraft.rpcharacters.utils.DurationParser;
import net.tfminecraft.rpcharacters.utils.Integrator;
import net.tfminecraft.rpcharacters.enums.Status;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;


public class Database {
	private JSONObject json = new JSONObject(); // org.json.simple
    JSONParser parser = new JSONParser();

	public static void log(Player p, String action) {
		try {
			// Base folder
			File baseFolder = new File("plugins/RPCharacters/logs");
			if (!baseFolder.exists()) baseFolder.mkdirs();

			// Get first letter, lowercase
			String firstLetter = p.getName().substring(0, 1).toLowerCase(Locale.ROOT);

			// Subfolder (A-Z)
			File subFolder = new File(baseFolder, firstLetter);
			if (!subFolder.exists()) subFolder.mkdirs();

			// The player's log file
			File logFile = new File(subFolder, p.getName() + ".txt");

			// Write to file (append mode)
			FileWriter writer = new FileWriter(logFile, true);

			// Log format: timestamp + action
			DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
			String timestamp = LocalDateTime.now().format(formatter);
			String logEntry = "[" + timestamp + "] " + action + System.lineSeparator();

			writer.write(logEntry);
			writer.close();

		} catch (IOException e) {
			e.printStackTrace();
		}
	}


	public PlayerData loadPlayer(Player p) {
		File file = new File("plugins/RPCharacters/data/playerdata", p.getUniqueId().toString()+".json");
		if (file.exists()) {
	try {
				json = readObject(file);
				List<String> pendingMmoRemoves = pendingMmoRemoves(json);
				Long lastCharacterSwitchAtMs = null;
				if (json.containsKey("last-character-switch-ms")) {
					lastCharacterSwitchAtMs = ((Number) json.get("last-character-switch-ms")).longValue();
				} else if (json.containsKey("cooldown")) {
					int remainingMinutes = (int) Math.round(((Number) json.get("cooldown")).doubleValue());
					lastCharacterSwitchAtMs = PermissionGroupService.migrateLegacyCooldownMinutes(remainingMinutes);
				}
				boolean eighteen = json.containsKey("eighteen") ? Boolean.parseBoolean(String.valueOf(json.get("eighteen"))) : false;
				List<String> completedStages = new ArrayList<>();
				int i = 0;
				JSONArray stageArray = (JSONArray) json.get("completed stages");
				while(stageArray != null && i < stageArray.size()) {
					completedStages.add(stageArray.get(i).toString());
					i++;
				}
				int createdAtEpochSeconds = DurationParser.resolveCreatedAtEpochSeconds(
						json.containsKey("created-at"),
						json.containsKey("created-at") ? ((Number) json.get("created-at")).intValue() : 0,
						json.containsKey("account-playtime-seconds"),
						json.containsKey("account-playtime-seconds") ? ((Number) json.get("account-playtime-seconds")).intValue() : 0,
						file);
				Integer accountSkillPointsTotal = null;
				if (json.containsKey("account-skill-points-total")) {
					accountSkillPointsTotal = ((Number) json.get("account-skill-points-total")).intValue();
				}
				PlayerData pd = new PlayerData(p, completedStages, lastCharacterSwitchAtMs, eighteen, createdAtEpochSeconds,
						accountSkillPointsTotal);
				if (json.containsKey("account-attribute-points-total")) {
					pd.setAccountAttributePointsTotal(((Number) json.get("account-attribute-points-total")).intValue());
				}
				if (json.get("last-free-character") instanceof String lastFree) {
					pd.setLastFreeCharacterId(lastFree);
				}
				loadAccountProfessionPoints(pd, json);
				loadInvestigationPoints(pd, json);
				PlayerTutorialFields.load(pd, json);
				PlayerClassLevelFields.load(pd, json);
				PlayerSkillRewardFields.load(pd, json);
				PlayerItemPointFields.load(pd, json);
				if (json.containsKey("last-kit-claims")) {
					loadLastKitClaims(pd, json.get("last-kit-claims"));
				} else if (json.containsKey("last-kit-grant-ms")) {
					pd.setLastKitGrantAtMs(((Number) json.get("last-kit-grant-ms")).longValue());
				}
				loadCharacters(pd);
				pd.setPendingMmoAttributeRemoves(pendingMmoRemoves);
				return pd;
			} catch (Exception ex) {
				ex.printStackTrace();
			}
        }
		return null;
	}

	/**
	 * Load player data by UUID without requiring an online Player.
	 * Returns a new empty PlayerData if no file exists.
	 */
	public PlayerData loadPlayerData(java.util.UUID uuid) {
		if (uuid == null) {
			return null;
		}
		File file = new File("plugins/RPCharacters/data/playerdata", uuid.toString() + ".json");
		org.bukkit.entity.Player online = Bukkit.getPlayer(uuid);
		if (online != null) {
			return file.exists() ? loadPlayer(online) : new PlayerData(online);
		}
		return loadSavedAccount(readSavedAccount(uuid));
	}

	/** An account's saved files as text, read before any races or traits are resolved. */
	public record SavedAccount(java.util.UUID uuid, String playerJson, long playerModifiedMs,
			List<SavedCharacter> characters) {
	}

	public record SavedCharacter(File file, String json, long modifiedMs) {
	}

	/**
	 * Reads an offline account's files without parsing them, so it is safe on any thread.
	 * Returns null when the account file exists but cannot be read.
	 */
	public static SavedAccount readSavedAccount(java.util.UUID uuid) {
		File file = new File("plugins/RPCharacters/data/playerdata", uuid.toString() + ".json");
		if (!file.exists()) {
			return new SavedAccount(uuid, null, -1L, List.of());
		}
		try {
			long modifiedMs = file.lastModified();
			String playerJson = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
			return new SavedAccount(uuid, playerJson, modifiedMs, readCharacterFiles(uuid));
		} catch (IOException ex) {
			ex.printStackTrace();
			return null;
		}
	}

	/** Main thread only: resolves races and traits, which a reload rebuilds there. */
	public PlayerData loadSavedAccount(SavedAccount saved) {
		if (saved == null) {
			return null;
		}
		java.util.UUID uuid = saved.uuid();
		if (saved.playerJson() == null) {
			return new PlayerData(uuid);
		}
		try {
			json = (JSONObject) parser.parse(saved.playerJson());
			Long lastCharacterSwitchAtMs = null;
			if (json.containsKey("last-character-switch-ms")) {
				lastCharacterSwitchAtMs = ((Number) json.get("last-character-switch-ms")).longValue();
			} else if (json.containsKey("cooldown")) {
				int remainingMinutes = (int) Math.round(((Number) json.get("cooldown")).doubleValue());
				lastCharacterSwitchAtMs = PermissionGroupService.migrateLegacyCooldownMinutes(remainingMinutes);
			}
			boolean eighteen = json.containsKey("eighteen") ? Boolean.parseBoolean(String.valueOf(json.get("eighteen"))) : false;
			List<String> completedStages = new ArrayList<>();
			int i = 0;
			JSONArray stageArray = (JSONArray) json.get("completed stages");
			if (stageArray != null) {
				while (i < stageArray.size()) {
					completedStages.add(stageArray.get(i).toString());
					i++;
				}
			}
			int createdAtEpochSeconds = DurationParser.resolveCreatedAtEpochSeconds(
					json.containsKey("created-at"),
					json.containsKey("created-at") ? ((Number) json.get("created-at")).intValue() : 0,
					json.containsKey("account-playtime-seconds"),
					json.containsKey("account-playtime-seconds") ? ((Number) json.get("account-playtime-seconds")).intValue() : 0,
					saved.playerModifiedMs());
			Integer accountSkillPointsTotal = null;
			if (json.containsKey("account-skill-points-total")) {
				accountSkillPointsTotal = ((Number) json.get("account-skill-points-total")).intValue();
			}
			PlayerData pd = new PlayerData(
					uuid, completedStages, lastCharacterSwitchAtMs, eighteen, createdAtEpochSeconds,
					accountSkillPointsTotal);
			if (json.containsKey("account-attribute-points-total")) {
				pd.setAccountAttributePointsTotal(((Number) json.get("account-attribute-points-total")).intValue());
			}
			if (json.get("last-free-character") instanceof String lastFree) {
				pd.setLastFreeCharacterId(lastFree);
			}
			loadAccountProfessionPoints(pd, json);
			loadInvestigationPoints(pd, json);
			PlayerTutorialFields.load(pd, json);
			PlayerClassLevelFields.load(pd, json);
			PlayerSkillRewardFields.load(pd, json);
			PlayerItemPointFields.load(pd, json);
			if (json.containsKey("last-kit-claims")) {
				loadLastKitClaims(pd, json.get("last-kit-claims"));
			} else if (json.containsKey("last-kit-grant-ms")) {
				pd.setLastKitGrantAtMs(((Number) json.get("last-kit-grant-ms")).longValue());
			}
			pd.setPendingMmoAttributeRemoves(pendingMmoRemoves(json));
			for (SavedCharacter character : saved.characters()) {
				loadCharacter(pd, character);
			}
			return pd;
		} catch (Exception ex) {
			ex.printStackTrace();
			return null;
		}
	}

	private static List<String> pendingMmoRemoves(JSONObject data) {
		List<String> pending = new ArrayList<>();
		if (data.containsKey("to remove")) {
			for (Object removal : (JSONArray) data.get("to remove")) {
				pending.add(removal.toString());
			}
		}
		return pending;
	}

	private JSONObject readObject(File file) throws IOException, org.json.simple.parser.ParseException {
		try (InputStreamReader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
			return (JSONObject) parser.parse(reader);
		}
	}

	private static File characterFolder(java.util.UUID uuid) {
		return new File("plugins/RPCharacters/data/characterdata", uuid.toString());
	}

	/**
	 * Character file ids in the player's folder.
	 * An empty list means the folder is absent. Null means the folder exists but could not be listed.
	 */
	public List<String> listCharacterFileIds(java.util.UUID uuid) {
		if (uuid == null) {
			return List.of();
		}
		File folder = characterFolder(uuid);
		if (!folder.exists()) {
			return List.of();
		}
		if (!folder.isDirectory()) {
			return null;
		}
		File[] files = folder.listFiles();
		if (files == null) {
			return null;
		}
		List<String> ids = new ArrayList<>();
		for (File file : files) {
			if (!file.isFile() || isStagingFile(file)) {
				continue;
			}
			String name = file.getName();
			if (name.endsWith(".json")) {
				name = name.substring(0, name.length() - ".json".length());
			}
			if (!name.isBlank()) {
				ids.add(name);
			}
		}
		return ids;
	}

	private static boolean isStagingFile(File file) {
		String name = file.getName();
		return name.startsWith(".rpcharacters-") && name.endsWith(".tmp");
	}

	public void loadCharacters(PlayerData pd) {
		for (SavedCharacter character : readCharacterFiles(pd.getUniqueId())) {
			loadCharacter(pd, character);
		}
	}

	private static List<SavedCharacter> readCharacterFiles(java.util.UUID uuid) {
		File folder = characterFolder(uuid);
		if (!folder.exists() || !folder.isDirectory()) {
			return List.of();
		}
		File[] files = folder.listFiles();
		if (files == null) {
			String message = "Could not list character files for " + uuid
					+ " in " + folder.getAbsolutePath() + "; roster push will be skipped";
			if (net.tfminecraft.rpcharacters.RPCharacters.plugin != null) {
				net.tfminecraft.rpcharacters.RPCharacters.plugin.getLogger().severe(message);
			} else {
				System.err.println("[RPCharacters] " + message);
			}
			return List.of();
		}
		List<SavedCharacter> characters = new ArrayList<>();
		for (final File file : files) {
			if (file.isDirectory() || isStagingFile(file)) {
				continue;
			}
			try {
				long modifiedMs = file.lastModified();
				String contents = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
				characters.add(new SavedCharacter(file, contents, modifiedMs));
			} catch (Exception ex) {
				logSkippedCharacter(uuid, file, ex);
			}
		}
		return characters;
	}

	private static void logSkippedCharacter(java.util.UUID uuid, File file, Exception ex) {
		String message = "Skipped character file " + file.getAbsolutePath()
				+ " for " + uuid + "; it stays on disk and will not be removed from the website roster";
		if (net.tfminecraft.rpcharacters.RPCharacters.plugin != null) {
			net.tfminecraft.rpcharacters.RPCharacters.plugin.getLogger().log(
					java.util.logging.Level.SEVERE, message, ex);
		} else {
			System.err.println("[RPCharacters] " + message);
			ex.printStackTrace();
		}
	}

	private void loadCharacter(PlayerData pd, SavedCharacter saved) {
		try {
			json = (JSONObject) parser.parse(saved.json());
			String id = (String) json.get("id");
			String name = (String) json.get("name");
			Status status = Status.valueOf(((String) json.get("status")).toUpperCase(Locale.ROOT));
			Boolean active = Boolean.parseBoolean(String.valueOf(json.get("active")));
			String savedRace = (String) json.get("race");
			Race r = RaceLoader.getByString(savedRace);
			boolean raceMissing = r == null && savedRace != null && !savedRace.isBlank();
				String mmoClass = json.containsKey("class") ? (String) json.get("class") : null;
			if(r == null) {
				r = RaceLoader.get().get(0);
				if (raceMissing) RaceLoader.reportMissing(savedRace, r);
			}
			List<Trait> traits = new ArrayList<Trait>();
			Map<Integer, String> missingTraits = new HashMap<>();
			int i = 0;
			JSONArray traitArray = (JSONArray) json.get("traits");
			while(i < traitArray.size()) {
				Trait t = TraitLoader.getByString(traitArray.get(i).toString());
				if(t != null) {
					traits.add(t);
				} else {
					String missing = traitArray.get(i).toString();
					TraitLoader.reportMissing(missing);
					missingTraits.put(i, missing);
				}
				i++;
			}
			List<String> clues = new ArrayList<>();
			if (json.containsKey("clues")) {
				JSONArray clueArray = (JSONArray) json.get("clues");
				int j = 0;
				while (j < clueArray.size()) {
					clues.add(clueArray.get(j).toString());
					j++;
				}
			}
			RPCharacter c = new RPCharacter(pd.getPlayer(), id, name, active, status, r, traits, mmoClass, clues);
			if (raceMissing) c.keepMissingRace(savedRace);
			missingTraits.forEach(c::keepMissingTrait);
			int createdAtEpochSeconds = DurationParser.resolveCreatedAtEpochSeconds(
					json.containsKey("created-at"),
					json.containsKey("created-at") ? ((Number) json.get("created-at")).intValue() : 0,
					json.containsKey("playtime-seconds"),
					json.containsKey("playtime-seconds") ? ((Number) json.get("playtime-seconds")).intValue() : 0,
					saved.modifiedMs());
			c.setCreatedAtEpochSeconds(createdAtEpochSeconds);
			if (json.containsKey("online-playtime-seconds")) {
				c.setOnlinePlaytimeSeconds(((Number) json.get("online-playtime-seconds")).intValue());
			}
			c.setArcanumRolled(Boolean.TRUE.equals(json.get("arcanum-rolled")));
			if (json.containsKey("last-played-at-ms")) {
				c.setLastPlayedAt(java.time.Instant.ofEpochMilli(((Number) json.get("last-played-at-ms")).longValue()));
			}
			if (json.containsKey("death-id")) {
				c.setDeathRecord(java.util.UUID.fromString((String) json.get("death-id")),
						java.time.Instant.ofEpochMilli(((Number) json.get("died-at-ms")).longValue()));
			}
			c.setConversationCounts(loadConversationCounts(json));
			c.setConversationLastAtMs(loadConversationLastAt(json));
			loadPersonaFields(c, json);
			loadProfessionFields(c, json);
			loadExtraAttributeAllocation(c, json);
			loadTraitState(c, json);
			loadLastLocation(c, json);
			CharacterEvilRpFields.load(c, json);
			CharacterStageChangeFields.load(c, json);
			CharacterClassPickFields.load(c, json);
			CharacterWillFields.load(c, json);
			loadNutritionFields(c, json);
			c.ensureTraitStateDefaults();
			if (!Boolean.TRUE.equals(c.isActive()) && c.removeExpiredDurationTraits(System.currentTimeMillis())) {
				c.update();
			}
			if (c.getSlug() == null || c.getSlug().isBlank()) {
				pd.assignSlug(c);
			}
			pd.addCharacter(c);
			net.tfminecraft.rpcharacters.mail.MailRecipientDirectory.upsert(pd.getUniqueId(), c);
		} catch (Exception ex) {
			logSkippedCharacter(pd.getUniqueId(), saved.file(), ex);
		}
	}

	public void savePlayer(PlayerData pd) {
		trySavePlayer(pd);
	}

	/** Returns whether all character files and account data were persisted. */
	@SuppressWarnings("unchecked")
	public boolean trySavePlayer(PlayerData pd) {
		try {
			File subFolder = new File("plugins/RPCharacters/data/characterdata", pd.getUniqueId().toString());
			if(!subFolder.exists()) subFolder.mkdirs();
			File file = new File("plugins/RPCharacters/data/playerdata", pd.getUniqueId().toString()+".json");
			file.getParentFile().mkdirs();
            HashMap<String, Object> defaults = new HashMap<String, Object>();
	json = new JSONObject();
	defaults.put("eighteen", String.valueOf(pd.isEighteen()));
			if (pd.getLastCharacterSwitchAtMs() != null) {
				defaults.put("last-character-switch-ms", pd.getLastCharacterSwitchAtMs());
			}
			if (pd.getLastFreeCharacterId() != null) {
				defaults.put("last-free-character", pd.getLastFreeCharacterId());
			}
	int i = 0;
	JSONArray stageArray = new JSONArray();
	while(i < pd.getCompletedStages().size()) {
		stageArray.add(pd.getCompletedStages().get(i));
		i++;
	}
	defaults.put("completed stages", stageArray);
			if (pd.getCreatedAtEpochSeconds() > 0) {
				defaults.put("created-at", pd.getCreatedAtEpochSeconds());
			}
			if (!pd.needsSkillPointsMigration()) {
				defaults.put("account-skill-points-total", pd.getAccountSkillPointsTotal());
			}
			if (!pd.needsAttributePointsMigration()) {
				defaults.put("account-attribute-points-total", pd.getAccountAttributePointsTotal());
			}
			if (pd.isProfessionPointsInitialized()) {
				defaults.put("account-profession-points", toAccountProfessionPointsJson(pd.getAccountProfessionPointsMap()));
				defaults.put("profession-points-initialized", "true");
			}
			if (!pd.needsInvestigationPointsInit()) {
				defaults.put("investigation-points", pd.getInvestigationPoints());
			}
			if (pd.getLastInvestigationRegenMs() != null) {
				defaults.put("investigation-regen-ms", pd.getLastInvestigationRegenMs());
			}
			PlayerTutorialFields.save(defaults, pd);
			PlayerClassLevelFields.save(defaults, pd);
			PlayerSkillRewardFields.save(defaults, pd);
			PlayerItemPointFields.save(defaults, pd);
			if (!pd.getLastKitClaimAtMsMap().isEmpty()) {
				JSONObject claims = new JSONObject();
				for (var entry : pd.getLastKitClaimAtMsMap().entrySet()) {
					if (entry.getKey() != null && entry.getValue() != null) {
						claims.put(entry.getKey(), entry.getValue());
					}
				}
				defaults.put("last-kit-claims", claims);
			}
	List<String> pendingRemoves = pd.getPendingMmoAttributeRemoves();
	for(RPCharacter c : pd.getCharacters()) {
		if (!trySaveCharacter(pd, c)) return false;
		if(c.isActive() && pd.getPlayer() != null && pendingRemoves.isEmpty()) {
		Integrator integrator = new Integrator();

		i = 0;
	JSONArray removeArray = new JSONArray();
	List<String> remove = integrator.getRemoveList(pd.getPlayer(), c);
	while(i < remove.size()) {
		removeArray.add(remove.get(i));
		i++;
	}
	defaults.put("to remove", removeArray);
	}
	}
	if (!pendingRemoves.isEmpty()) {
		JSONArray pendingArray = new JSONArray();
		pendingArray.addAll(pendingRemoves);
		defaults.put("to remove", pendingArray);
	}
	return save(file, defaults);
        } catch (Throwable ex) {
			ex.printStackTrace();
			return false;
        }
	}
	public void saveCharacter(PlayerData pd, RPCharacter c) {
		trySaveCharacter(pd, c);
	}

	/** Forces a file or directory channel to disk. Replaced in tests to observe the order. */
	interface ChannelSync {
		void force(FileChannel channel) throws IOException;
	}

	static ChannelSync sync = channel -> channel.force(true);

	/** Returns whether this character was persisted before directory publication. */
	public boolean trySaveCharacter(PlayerData pd, RPCharacter c) {
		return trySaveCharacter(pd, c, false);
	}

	/**
	 * Like {@link #trySaveCharacter}, but returns true only once the file and its directory entry
	 * are forced to disk, so a power loss can't undo it. Used before posting a payment.
	 */
	public boolean trySaveCharacterDurably(PlayerData pd, RPCharacter c) {
		return trySaveCharacter(pd, c, true);
	}

	@SuppressWarnings("unchecked")
	private boolean trySaveCharacter(PlayerData pd, RPCharacter c, boolean durable) {
		try {
			File dir = new File("plugins/RPCharacters/data/characterdata", pd.getUniqueId().toString());
			if (!dir.exists()) {
				dir.mkdirs();
			}
			Path ownerDirectory = dir.toPath().toAbsolutePath().normalize();
			Path characterFile = ownerDirectory.resolve(c.getId() + ".json").normalize();
			if (!ownerDirectory.equals(characterFile.getParent())) {
				throw new IllegalArgumentException("Character id must name a file inside its owner's directory");
			}
			File file = characterFile.toFile();
			file.getParentFile().mkdirs();
            HashMap<String, Object> defaults = new HashMap<String, Object>();
	json = new JSONObject();
	defaults.put("id", c.getId());
	defaults.put("name", c.getName());
	defaults.put("status", c.getStatus().toString());
	defaults.put("race", c.getSavedRaceId());
	defaults.put("active", c.isActive().toString());
			if(c.hasMMOClass()) defaults.put("class", c.getMMOClass());
	JSONArray traitArray = new JSONArray();
	traitArray.addAll(c.getSavedTraitIds());
	defaults.put("traits", traitArray);
	int i = 0;
	JSONArray clueArray = new JSONArray();
	while (i < c.getPlayerClues().size()) {
		clueArray.add(c.getPlayerClues().get(i));
		i++;
	}
	defaults.put("clues", clueArray);
			if (c.getCreatedAtEpochSeconds() > 0) {
				defaults.put("created-at", c.getCreatedAtEpochSeconds());
			}
			// Distinct from the legacy "playtime-seconds" key, which DurationParser reads as a
			// created-at fallback. Reusing that name would corrupt character ages.
			defaults.put("online-playtime-seconds", c.getOnlinePlaytimeSeconds());
			if (c.isArcanumRolled()) {
				defaults.put("arcanum-rolled", true);
			}
			if (c.getLastPlayedAt() != null) {
				defaults.put("last-played-at-ms", c.getLastPlayedAt().toEpochMilli());
			}
			if (c.getDeathId() != null) {
				defaults.put("death-id", c.getDeathId().toString());
				defaults.put("died-at-ms", c.getDiedAt().toEpochMilli());
			}
			defaults.put("conversations", toConversationCountsJson(c.getConversationCounts()));
			defaults.put("conversation-last-at", toConversationLastAtJson(c.getConversationLastAtMs()));
			savePersonaFields(defaults, c);
			saveProfessionFields(defaults, c);
			saveExtraAttributeAllocation(defaults, c);
			saveTraitState(defaults, c);
			saveLastLocation(defaults, c);
			CharacterEvilRpFields.save(defaults, c);
			CharacterStageChangeFields.save(defaults, c);
			CharacterClassPickFields.save(defaults, c);
			CharacterWillFields.save(defaults, c);
			saveNutritionFields(defaults, c);
			if (!(durable ? save(file, defaults, true) : save(file, defaults))) return false;
			net.tfminecraft.rpcharacters.identity.CharacterIdentityService.saved(pd.getUniqueId(), c);
			net.tfminecraft.rpcharacters.playtime.CharacterPlaytimeDirectory.upsert(pd.getUniqueId(), c);
			net.tfminecraft.rpcharacters.mail.MailRecipientDirectory.upsert(pd.getUniqueId(), c);
			return true;
        } catch (Throwable ex) {
			ex.printStackTrace();
			return false;
        }
	}
	public boolean save(File file, HashMap<String, Object> defaults) {
		return save(file, defaults, false);
	}

	/** {@code durable} forces the staged file before the rename and the directory after it. */
	@SuppressWarnings("unchecked")
	boolean save(File file, HashMap<String, Object> defaults, boolean durable) {
	  Path staged = null;
	  try {
		  JSONObject toSave = new JSONObject();

	    for (String s : defaults.keySet()) {
	      Object o = defaults.get(s);
	      if (o instanceof String) {
	        toSave.put(s, getString(s, defaults));
	      } else if (o instanceof Boolean) {
	        toSave.put(s, getBoolean(s, defaults));
	      } else if (o instanceof Long) {
	        toSave.put(s, getLong(s, defaults));
	      } else if (o instanceof Double) {
	        toSave.put(s, getDouble(s, defaults));
	      } else if (o instanceof Integer) {
	        toSave.put(s, getInteger(s, defaults));
	      } else if (o instanceof JSONObject) {
	        toSave.put(s, getObject(s, defaults));
	      } else if (o instanceof JSONArray) {
	        toSave.put(s, getArray(s, defaults));
	      }
	    }

	    TreeMap<String, Object> treeMap = new TreeMap<String, Object>(String.CASE_INSENSITIVE_ORDER);
	    treeMap.putAll(toSave);

	   Gson g = new GsonBuilder().setPrettyPrinting().create();
	   String prettyJsonString = g.toJson(treeMap);

	    Path target = file.toPath().toAbsolutePath();
	    staged = Files.createTempFile(target.getParent(), ".rpcharacters-", ".tmp");
	    Files.writeString(staged, prettyJsonString, StandardCharsets.UTF_8);
	    if (durable) {
	      try (FileChannel channel = FileChannel.open(staged, StandardOpenOption.WRITE)) {
	        sync.force(channel);
	      }
	    }
	    Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
	    if (durable) {
	      // Fails closed: the caller must not act on a save whose rename may not survive a power loss.
	      for (Path parent = target.getParent(); parent != null; parent = parent.getParent()) {
	        try (FileChannel directory = FileChannel.open(parent, StandardOpenOption.READ)) {
	          sync.force(directory);
	        }
	      }
	    }

	    return true;
	  } catch (Exception ex) {
	    if (staged != null) {
	      try {
	        Files.deleteIfExists(staged);
	      } catch (IOException cleanupFailure) {
	        ex.addSuppressed(cleanupFailure);
	      }
	    }
	    ex.printStackTrace();
	    return false;
	  }
	}

	public String getRawData(String key, HashMap<String, Object> defaults) {
	    return json.containsKey(key) ? json.get(key).toString()
	       : (defaults.containsKey(key) ? defaults.get(key).toString() : key);
	  }

	  // Keep the existing legacy text representation, formatting, and exact-string comparisons.
	  @SuppressWarnings("deprecation")
	  public String getString(String key, HashMap<String, Object> defaults) {
	    return ChatColor.translateAlternateColorCodes('&', getRawData(key, defaults));
	  }

	  public boolean getBoolean(String key, HashMap<String, Object> defaults) {
	    return Boolean.valueOf(getRawData(key, defaults));
	  }

	  private long getLong(String key, HashMap<String, Object> defaults) {
	    Object value = json.containsKey(key) ? json.get(key) : defaults.get(key);
	    // Check the exact floating-point value, including the long-range boundaries.
	    BigDecimal number = value instanceof Double floating
	        ? new BigDecimal(floating.doubleValue()) : new BigDecimal(value.toString());
	    return number.longValueExact();
	  }

	  public double getDouble(String key, HashMap<String, Object> defaults) {
	    try {
	      return Double.parseDouble(getRawData(key, defaults));
	    } catch (Exception ex) { }
	    return -1;
	  }

	  public double getInteger(String key, HashMap<String, Object> defaults) {
	    try {
	      return Integer.parseInt(getRawData(key, defaults));
	    } catch (Exception ex) { }
	    return -1;
	  }

	  public JSONObject getObject(String key, HashMap<String, Object> defaults) {
	     return json.containsKey(key) ? (JSONObject) json.get(key)
	       : (defaults.containsKey(key) ? (JSONObject) defaults.get(key) : new JSONObject());
	  }

	  public JSONArray getArray(String key, HashMap<String, Object> defaults) {
		     return json.containsKey(key) ? (JSONArray) json.get(key)
		       : (defaults.containsKey(key) ? (JSONArray) defaults.get(key) : new JSONArray());
	  }

	private Map<String, Integer> loadConversationCounts(JSONObject characterJson) {
		Map<String, Integer> counts = new HashMap<>();
		if (!characterJson.containsKey("conversations")) {
			return counts;
		}
		Object raw = characterJson.get("conversations");
		if (!(raw instanceof JSONObject)) {
			return counts;
		}
		JSONObject conversations = (JSONObject) raw;
		for (Object key : conversations.keySet()) {
			Object value = conversations.get(key);
			if (value instanceof Number) {
				counts.put(key.toString(), ((Number) value).intValue());
			}
		}
		return counts;
	}

	private Map<String, Long> loadConversationLastAt(JSONObject characterJson) {
		Map<String, Long> lastAt = new HashMap<>();
		if (!characterJson.containsKey("conversation-last-at")) {
			return lastAt;
		}
		Object raw = characterJson.get("conversation-last-at");
		if (!(raw instanceof JSONObject)) {
			return lastAt;
		}
		JSONObject conversationLastAt = (JSONObject) raw;
		for (Object key : conversationLastAt.keySet()) {
			Object value = conversationLastAt.get(key);
			if (value instanceof Number) {
				lastAt.put(key.toString(), ((Number) value).longValue());
			}
		}
		return lastAt;
	}

	private JSONObject toConversationCountsJson(Map<String, Integer> counts) {
		return counts == null ? new JSONObject() : new JSONObject(counts);
	}

	private JSONObject toConversationLastAtJson(Map<String, Long> lastAt) {
		return lastAt == null ? new JSONObject() : new JSONObject(lastAt);
	}

	private void loadLastLocation(RPCharacter character, JSONObject characterJson) {
		if (characterJson == null || !characterJson.containsKey("last-location")) {
			return;
		}
		Object raw = characterJson.get("last-location");
		if (!(raw instanceof JSONObject loc)) {
			return;
		}
		Object worldRaw = loc.get("world");
		Object xRaw = loc.get("x");
		Object yRaw = loc.get("y");
		Object zRaw = loc.get("z");
		if (!(worldRaw instanceof String world) || world.isBlank()) {
			return;
		}
		if (!(xRaw instanceof Number) || !(yRaw instanceof Number) || !(zRaw instanceof Number)) {
			return;
		}
		character.setLastLocation(
				world,
				((Number) xRaw).doubleValue(),
				((Number) yRaw).doubleValue(),
				((Number) zRaw).doubleValue());
	}

	private void loadNutritionFields(RPCharacter character, JSONObject characterJson) {
		if (characterJson.containsKey("food-value")) {
			character.setFoodValue(((Number) characterJson.get("food-value")).intValue());
		} else {
			character.setFoodValue(RPCharacter.MAX_FOOD_VALUE);
		}
		CharacterNutritionFields.load(character, characterJson);
	}

	private void saveNutritionFields(HashMap<String, Object> defaults, RPCharacter c) {
		CharacterNutritionFields.save(defaults, c);
	}

	@SuppressWarnings("unchecked")
	private void saveLastLocation(HashMap<String, Object> defaults, RPCharacter character) {
		if (character == null || !character.hasLastLocation()) {
			return;
		}
		JSONObject loc = new JSONObject();
		loc.put("world", character.getLastLocationWorld());
		loc.put("x", character.getLastLocationX());
		loc.put("y", character.getLastLocationY());
		loc.put("z", character.getLastLocationZ());
		defaults.put("last-location", loc);
	}

	private void loadPersonaFields(RPCharacter character, JSONObject characterJson) {
		if (characterJson.containsKey("alias")) {
			character.setAlias((String) characterJson.get("alias"));
		}
		if (characterJson.containsKey("gender")) {
			character.setGender((String) characterJson.get("gender"));
		}
		if (characterJson.containsKey("description")) {
			character.setPersonaDescription((String) characterJson.get("description"));
		}
		if (characterJson.containsKey("name-colour")) {
			Object raw = characterJson.get("name-colour");
			if (raw instanceof JSONObject colourJson) {
				character.setNameColour(NameColour.fromJson(colourJson));
			}
		}
		if (characterJson.containsKey("name-colour-staff")) {
			character.setNameColourStaffOverride(Boolean.parseBoolean(characterJson.get("name-colour-staff").toString()));
		}
		if (characterJson.containsKey("birthday")) {
			character.setBirthday((String) characterJson.get("birthday"));
		}
		if (characterJson.containsKey("slug")) {
			character.setSlug((String) characterJson.get("slug"));
		}
		character.setMailListed(!"false".equalsIgnoreCase(String.valueOf(characterJson.get("mail-listed"))));
		if (characterJson.containsKey("hidden")) {
			character.setHidden(Boolean.parseBoolean(characterJson.get("hidden").toString()));
		}
		if (characterJson.containsKey("prison-switch")) {
			character.setPrisonSwitch(Boolean.parseBoolean(characterJson.get("prison-switch").toString()));
		}
		if (characterJson.containsKey("kit-statuses")) {
			Object raw = characterJson.get("kit-statuses");
			if (raw instanceof JSONObject statuses) {
				for (Object keyObj : statuses.keySet()) {
					String kitId = keyObj.toString();
					Object val = statuses.get(keyObj);
					if (val == null) {
						continue;
					}
					character.setKitStatus(
							kitId,
							net.tfminecraft.rpcharacters.kit.KitStatus.fromStorage(val.toString())
					);
				}
			}
		} else if (characterJson.containsKey("kit-status")) {
			character.setKitStatus(
					net.tfminecraft.rpcharacters.kit.KitStatus.fromStorage(characterJson.get("kit-status").toString())
			);
		}
		if (characterJson.containsKey("kit-customisations")) {
			Object raw = characterJson.get("kit-customisations");
			if (raw instanceof JSONObject kitJson) {
				for (Object keyObj : kitJson.keySet()) {
					String kitKey = keyObj.toString();
					Object entryObj = kitJson.get(keyObj);
					if (!(entryObj instanceof JSONObject entry)) {
						continue;
					}
					String displayName = entry.containsKey("display-name")
							? String.valueOf(entry.get("display-name"))
							: "";
					String skinSlug = entry.containsKey("skin-slug")
							? String.valueOf(entry.get("skin-slug"))
							: null;
					String path = entry.containsKey("path")
							? String.valueOf(entry.get("path"))
							: "";
					String iaNamespace = entry.containsKey("ia-namespace")
							? String.valueOf(entry.get("ia-namespace"))
							: "tfmc_submissions";
					List<String> lore = new ArrayList<>();
					if (entry.get("lore") instanceof JSONArray loreArr) {
						for (Object line : loreArr) {
							if (line != null) {
								lore.add(line.toString());
							}
						}
					}
					List<String> colours = new ArrayList<>();
					if (entry.get("name-colours") instanceof JSONArray carr) {
						for (Object c : carr) {
							if (c != null && !c.toString().isBlank()) {
								colours.add(c.toString().trim());
							}
						}
					}
					List<String> styles = new ArrayList<>();
					if (entry.get("name-styles") instanceof JSONArray sarr) {
						for (Object s : sarr) {
							if (s != null && !s.toString().isBlank()) {
								styles.add(s.toString().trim().toLowerCase(Locale.ROOT));
							}
						}
					}
					character.putKitCustomise(
							new net.tfminecraft.rpcharacters.kit.KitCustomiseData(
									kitKey, displayName, lore, skinSlug, path, iaNamespace, colours, styles
							)
					);
				}
			}
		}
	}

	@SuppressWarnings("unchecked")
	private void savePersonaFields(HashMap<String, Object> defaults, RPCharacter character) {
		if (character.getAlias() != null && !character.getAlias().isBlank()) {
			defaults.put("alias", character.getAlias());
		}
		if (character.getGender() != null && !character.getGender().isBlank()) {
			defaults.put("gender", character.getGender());
		}
		if (character.getPersonaDescription() != null && !character.getPersonaDescription().isBlank()) {
			defaults.put("description", character.getPersonaDescription());
		}
		if (character.getNameColour() != null) {
			defaults.put("name-colour", character.getNameColour().toJsonObject());
		}
		if (character.isNameColourStaffOverride()) {
			defaults.put("name-colour-staff", "true");
		}
		if (character.getBirthday() != null && !character.getBirthday().isBlank()) {
			defaults.put("birthday", character.getBirthday());
		}
		if (character.getSlug() != null && !character.getSlug().isBlank()) {
			defaults.put("slug", character.getSlug());
		}
		defaults.put("mail-listed", String.valueOf(character.isMailListed()));
		if (character.isHidden()) {
			defaults.put("hidden", "true");
		}
		if (character.isPrisonSwitch()) {
			defaults.put("prison-switch", "true");
		}
		if (!character.getKitStatuses().isEmpty()) {
			JSONObject statuses = new JSONObject();
			for (var entry : character.getKitStatuses().entrySet()) {
				if (entry.getKey() != null && entry.getValue() != null) {
					statuses.put(entry.getKey(), entry.getValue().toStorage());
				}
			}
			defaults.put("kit-statuses", statuses);
			// Legacy scalar for starter
			var starter = character.getKitStatus();
			if (starter != null) {
				defaults.put("kit-status", starter.toStorage());
			}
		}
		if (!character.getKitCustomisations().isEmpty()) {
			JSONObject kitJson = new JSONObject();
			for (var entry : character.getKitCustomisations().entrySet()) {
				var data = entry.getValue();
				if (data == null) {
					continue;
				}
				JSONObject one = new JSONObject();
				one.put("display-name", data.getDisplayName() != null ? data.getDisplayName() : "");
				JSONArray loreArr = new JSONArray();
				for (String line : data.getLore()) {
					loreArr.add(line);
				}
				one.put("lore", loreArr);
				if (data.getSkinSlug() != null && !data.getSkinSlug().isBlank()) {
					one.put("skin-slug", data.getSkinSlug());
				}
				if (data.getPath() != null && !data.getPath().isBlank()) {
					one.put("path", data.getPath());
				}
				if (data.getIaNamespace() != null && !data.getIaNamespace().isBlank()) {
					one.put("ia-namespace", data.getIaNamespace());
				}
				if (data.getNameColours() != null && !data.getNameColours().isEmpty()) {
					JSONArray carr = new JSONArray();
					for (String c : data.getNameColours()) {
						carr.add(c);
					}
					one.put("name-colours", carr);
				}
				if (data.getNameStyles() != null && !data.getNameStyles().isEmpty()) {
					JSONArray sarr = new JSONArray();
					for (String s : data.getNameStyles()) {
						sarr.add(s);
					}
					one.put("name-styles", sarr);
				}
				kitJson.put(data.getKitKey(), one);
			}
			defaults.put("kit-customisations", kitJson);
		}
	}

	@SuppressWarnings("unchecked")
	private void loadLastKitClaims(PlayerData pd, Object raw) {
		if (!(raw instanceof JSONObject claims) || pd == null) {
			return;
		}
		for (Object keyObj : claims.keySet()) {
			String kitId = keyObj != null ? keyObj.toString() : "";
			Object val = claims.get(keyObj);
			if (kitId.isBlank() || !(val instanceof Number)) {
				continue;
			}
			pd.setLastKitClaimAtMs(kitId, ((Number) val).longValue());
		}
	}

	private void loadInvestigationPoints(PlayerData pd, JSONObject playerJson) {
		if (playerJson.containsKey("investigation-points")) {
			pd.setInvestigationPoints(((Number) playerJson.get("investigation-points")).intValue());
		}
		if (playerJson.containsKey("investigation-regen-ms")) {
			pd.setLastInvestigationRegenMs(((Number) playerJson.get("investigation-regen-ms")).longValue());
		}
	}

	private void loadAccountProfessionPoints(PlayerData pd, JSONObject playerJson) {
		if (playerJson.containsKey("profession-points-initialized")) {
			pd.setProfessionPointsInitialized(Boolean.parseBoolean(playerJson.get("profession-points-initialized").toString()));
		}
		if (playerJson.containsKey("account-profession-points")) {
			JSONObject pointsJson = (JSONObject) playerJson.get("account-profession-points");
			for (Object key : pointsJson.keySet()) {
				pd.setAccountProfessionPoints(key.toString(), ((Number) pointsJson.get(key)).intValue());
			}
		}
	}

	@SuppressWarnings("unchecked")
	private JSONObject toAccountProfessionPointsJson(Map<String, Integer> points) {
		JSONObject object = new JSONObject();
		for (Map.Entry<String, Integer> entry : points.entrySet()) {
			object.put(entry.getKey(), entry.getValue());
		}
		return object;
	}

	private void loadProfessionFields(RPCharacter character, JSONObject characterJson) {
		if (characterJson.get("forfeited-profession-points") instanceof JSONObject forfeitedJson) {
			for (Object key : forfeitedJson.keySet()) {
				if (forfeitedJson.get(key) instanceof Number amount) {
					character.addForfeitedProfessionPoints(key.toString(), amount.intValue());
				}
			}
		}
		if (!characterJson.containsKey("profession-upgrades")) {
			return;
		}
		JSONArray upgradeArray = (JSONArray) characterJson.get("profession-upgrades");
		List<String> upgrades = new ArrayList<>();
		for (int i = 0; i < upgradeArray.size(); i++) {
			upgrades.add(upgradeArray.get(i).toString());
		}
		character.setProfessionUpgrades(upgrades);
	}

	@SuppressWarnings("unchecked")
	private void saveProfessionFields(HashMap<String, Object> defaults, RPCharacter character) {
		if (!character.getForfeitedProfessionPoints().isEmpty()) {
			JSONObject forfeitedJson = new JSONObject();
			forfeitedJson.putAll(character.getForfeitedProfessionPoints());
			defaults.put("forfeited-profession-points", forfeitedJson);
		}
		if (character.getProfessionUpgrades().isEmpty()) {
			return;
		}
		JSONArray upgradeArray = new JSONArray();
		for (String upgradeId : character.getProfessionUpgrades()) {
			upgradeArray.add(upgradeId);
		}
		defaults.put("profession-upgrades", upgradeArray);
	}

	private void loadExtraAttributeAllocation(RPCharacter character, JSONObject characterJson) {
		if (!characterJson.containsKey("extra-attribute-allocation")) {
			return;
		}
		Object raw = characterJson.get("extra-attribute-allocation");
		if (!(raw instanceof JSONObject)) {
			return;
		}
		JSONObject allocationJson = (JSONObject) raw;
		Map<String, Integer> allocation = new HashMap<>();
		for (Object key : allocationJson.keySet()) {
			Object value = allocationJson.get(key);
			if (value instanceof Number) {
				int amount = ((Number) value).intValue();
				if (amount > 0) {
					allocation.put(key.toString(), amount);
				}
			}
		}
		character.setExtraAttributeAllocation(allocation);
	}

	@SuppressWarnings("unchecked")
	private void saveExtraAttributeAllocation(HashMap<String, Object> defaults, RPCharacter character) {
		if (character.getSpentExtraAttributePoints() <= 0) {
			return;
		}
		JSONObject allocationJson = new JSONObject();
		for (Map.Entry<String, Integer> entry : character.getExtraAttributeAllocation().entrySet()) {
			allocationJson.put(entry.getKey(), entry.getValue());
		}
		defaults.put("extra-attribute-allocation", allocationJson);
	}

	@SuppressWarnings("unchecked")
	private void loadTraitState(RPCharacter character, JSONObject characterJson) {
		if (!characterJson.containsKey("trait-state")) {
			return;
		}
		Object raw = characterJson.get("trait-state");
		if (!(raw instanceof JSONObject stateJson)) {
			return;
		}
		for (Object keyObj : stateJson.keySet()) {
			String traitId = keyObj.toString();
			Object entryObj = stateJson.get(keyObj);
			if (!(entryObj instanceof JSONObject entry)) {
				continue;
			}
			if (entry.get("expires-at-ms") instanceof Number expiresAt) {
				character.setDurationExpiresAtMs(traitId, expiresAt.longValue());
			} else if (entry.get("duration-remaining-ms") instanceof Number remaining) {
				// Saved before durations ran in real time: the remaining time starts counting from now.
				character.setDurationRemainingMs(traitId, remaining.longValue());
			}
			if (entry.containsKey("fuel")) {
				Object fuelValue = entry.get("fuel");
				if (fuelValue instanceof Number number) {
					character.setFuel(traitId, number.doubleValue());
				}
			}
			if (Boolean.TRUE.equals(entry.get("second-limb"))) {
				character.markSecondLimb(traitId);
			}
		}
	}

	@SuppressWarnings("unchecked")
	private void saveTraitState(HashMap<String, Object> defaults, RPCharacter character) {
		JSONObject stateJson = new JSONObject();
		for (Map.Entry<String, TraitInstanceState> entry : character.getTraitStateMap().entrySet()) {
			TraitInstanceState state = entry.getValue();
			if (state == null || state.isEmpty()) {
				continue;
			}
			JSONObject traitStateJson = new JSONObject();
			if (state.hasDuration()) {
				traitStateJson.put("expires-at-ms", state.getExpiresAtMs());
				traitStateJson.put("duration-remaining-ms", state.getDurationRemainingMs());
			}
			if (state.hasFuel()) {
				traitStateJson.put("fuel", state.getFuel());
			}
			if (state.isSecondLimb()) {
				traitStateJson.put("second-limb", true);
			}
			if (!traitStateJson.isEmpty()) {
				stateJson.put(entry.getKey(), traitStateJson);
			}
		}
		if (!stateJson.isEmpty()) {
			defaults.put("trait-state", stateJson);
		}
	}
}
