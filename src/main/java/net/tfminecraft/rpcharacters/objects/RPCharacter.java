package net.tfminecraft.rpcharacters.objects;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import net.tfminecraft.rpcharacters.api.CharacterSkull;

import net.Indyuce.mmocore.MMOCore;
import net.Indyuce.mmocore.api.player.profess.PlayerClass;
import net.tfminecraft.rpcharacters.mmocore.AttributePointService;
import net.tfminecraft.rpcharacters.mmocore.ClassService;
import net.tfminecraft.rpcharacters.professions.ProfessionIntegrator;
import net.tfminecraft.rpcharacters.utils.Texts;
import net.tfminecraft.rpcharacters.professions.ProfessionRegistry;
import net.tfminecraft.rpcharacters.professions.ProfessionUpgradeDefinition;
import net.tfminecraft.rpcharacters.Cache;
import net.tfminecraft.rpcharacters.database.Database;
import net.tfminecraft.rpcharacters.identity.NameColour;
import net.tfminecraft.rpcharacters.loaders.RaceLoader;
import net.tfminecraft.rpcharacters.loaders.TraitLoader;
import net.tfminecraft.rpcharacters.objects.attributes.AttributeData;
import net.tfminecraft.rpcharacters.objects.attributes.AttributeModifier;
import net.tfminecraft.rpcharacters.objects.races.Race;
import net.tfminecraft.rpcharacters.objects.trait.Trait;
import net.tfminecraft.rpcharacters.objects.trait.TraitEffectResolver;
import net.tfminecraft.rpcharacters.utils.ClueFormatter;
import net.tfminecraft.rpcharacters.enums.ClueAddResult;
import net.tfminecraft.rpcharacters.enums.Status;

public class RPCharacter {
	private String id;
	private String name;
	private Player owner;

	private String mmoClass;
	
	private Boolean active;
	private Status status;
	
	private Race race;
	
	private List<String> desc = new ArrayList<>();
	
	private List<Trait> traits = new ArrayList<Trait>();

	/**
	 * Saved trait ids that are not loaded, such as those of a broken trait file, by their place in the saved list.
	 * They do nothing in game; saving writes them and their state back.
	 */
	private final TreeMap<Integer, String> missingTraits = new TreeMap<>();
	/** The saved race while it is not loaded and {@link #race} stands in for it; otherwise null. */
	private String missingRaceId;

	private final Map<String, TraitInstanceState> traitState = new HashMap<>();

	private List<String> playerClues = new ArrayList<>();

	private int createdAtEpochSeconds;
	/** Real time this character has spent online. Not wall-clock age; see getAgeSeconds. */
	private int onlinePlaytimeSeconds;
	/** True once this character has had its one Arcanum roll; see ArcanumRoll. */
	private boolean arcanumRolled;
	private Map<String, Integer> conversationCounts = new HashMap<>();
	private Map<String, Long> conversationLastAtMs = new HashMap<>();

	private String alias;
	private String slug;
	private boolean hidden;
	/** Staff mark for prison roleplay: switching into or out of this character skips the switch cooldown. */
	private boolean prisonSwitch;
	private boolean mailListed = true;
	/** Per grant-kit id. Empty/missing kit = legacy never claim for that kit. */
	private final Map<String, net.tfminecraft.rpcharacters.kit.KitStatus> kitStatuses =
			new HashMap<>();
	private final Map<String, net.tfminecraft.rpcharacters.kit.KitCustomiseData> kitCustomisations =
			new HashMap<>();
	private NameColour nameColour;
	private boolean nameColourStaffOverride;
	private String gender;
	private String personaDescription;
	private String birthday;

	private final Set<String> professionUpgrades = new LinkedHashSet<>();
	/** Points lost by removing upgrades, per lowercase profession id. They stay spent. */
	private final Map<String, Integer> forfeitedProfessionPoints = new HashMap<>();
	private final Map<String, Integer> extraAttributeAllocation = new HashMap<>();
	/** Per-character progress, held in memory only; its own files store it. */
	private net.tfminecraft.rpcharacters.progress.CharacterProgress progress;

	private String lastLocationWorld;
	private Double lastLocationX;
	private Double lastLocationY;
	private Double lastLocationZ;
	private java.time.Instant lastPlayedAt;
	private UUID deathId;
	private java.time.Instant diedAt;

	public java.time.Instant getLastPlayedAt() { return lastPlayedAt; }
	public void setLastPlayedAt(java.time.Instant at) { lastPlayedAt = at; }
	public UUID getDeathId() { return deathId; }
	public java.time.Instant getDiedAt() { return diedAt; }
	public void setDeathRecord(UUID id, java.time.Instant at) { deathId = id; diedAt = at; }

	private net.tfminecraft.rpcharacters.will.CharacterWill will = net.tfminecraft.rpcharacters.will.CharacterWill.NONE;

	public net.tfminecraft.rpcharacters.will.CharacterWill getWill() { return will; }
	public void setWill(net.tfminecraft.rpcharacters.will.CharacterWill will) { this.will = java.util.Objects.requireNonNull(will, "will"); }

	/** Never saved: every character starts nonlethal and returns to it when it becomes active. */
	private boolean pvpLethal;

	private int evilRpStrikes;
	/** Epoch ms when the evil RP session ends; 0 when there is none. Runs while offline. */
	private long evilRpSessionEndsAtMs;
	/** When the latest strike landed, so strikes can wear off. 0 when unknown. */
	private long lastStrikeAtMs;
	/** Killer UUID to the epoch ms of their latest strike on this character. */
	private final Map<UUID, Long> strikesByKillerAtMs = new LinkedHashMap<>();
	/** Paid changes made so far, keyed by stage id. Sets the next price. */
	private final Map<String, Integer> paidChangeCounts = new HashMap<>();
	/** Denars held for an open paid stage, saved so a crash can't lose the refund or the count. */
	private net.tfminecraft.rpcharacters.paidchange.PendingPaidChange pendingPaidChange;
	/** A paid class pick saved before its debit, cleared once the class is applied or refunded. */
	private net.tfminecraft.rpcharacters.classpick.PendingClassPick pendingClassPick;
	/** True once the character has picked a subclass, which uses up its free subclass pick. */
	private boolean subclassPicked;
	/** Class picks this character has paid for. */
	private int paidClassPicks;
	/** Epoch ms of the last free path switch (see ClassPickService); 0 when never used. */
	private long freePathSwitchAtMs;
	/** Upper-case ids of hidden classes this character may pick; see ClassUnlocks. */
	private final Set<String> unlockedClasses = new LinkedHashSet<>();
	/** Skill-point totals of classes that keep their own pool, keyed by upper-case class id; see ClassSkillPoints. */
	private final Map<String, Integer> classSkillPoints = new LinkedHashMap<>();
	/** Stage revision each stage's lock window was last opened for, keyed by stage id. */
	private final Map<String, Integer> stageRevisions = new HashMap<>();
	/** Epoch seconds a revision reset opened each stage's window; 0 counts from creation. */
	private final Map<String, Long> stageRevisionSince = new HashMap<>();

	public static final int MAX_FOOD_VALUE = 200;
	private static final int MAX_DIET_SCORE = 40;

	private int foodValue = MAX_FOOD_VALUE;
	private int dietScore;
	private int rawDietScore;
	private String lastDietTierId;
	
	private AttributeData attributeData;
	
	public RPCharacter(Player p) {
		owner = p;
		attributeData = new AttributeData();
		status = Status.ALIVE;
		active = false;
		id = UUID.randomUUID().toString();
	}
	public RPCharacter(Player p, String i, String n, Boolean a, Status s, Race r, List<Trait> t, String c) {
		this(p, i, n, a, s, r, t, c, new ArrayList<>());
	}

	public RPCharacter(Player p, String i, String n, Boolean a, Status s, Race r, List<Trait> t, String c, List<String> clues) {
		owner = p;
		attributeData = new AttributeData();
		status = s;
		active = a;
		id = i;
		name = n;
		race = r;
		traits = t;
		mmoClass = c;
		playerClues = new ArrayList<>();
		if (clues != null) {
			for (String clue : clues) {
				playerClues.add(ClueFormatter.format(clue));
			}
		}
		update();
	}
	
	/** Refresh race and trait sheet data. Class sync waits until MMOCore player data is ready. */
	public void update() {
		attributeData = new AttributeData();
		attributeData.mergeFrom(race.getRaceData().getAttributeData());
		desc = new ArrayList<>();
		for(Trait t : traits) {
			if(Cache.backgroundTraitTypes.contains(t.getTraitData().getKey())) {
				java.util.List<String> loreLines = new java.util.ArrayList<>();
				for(String s : t.getDesc()) {
					if (s != null && !s.isBlank()) {
						loreLines.add(s);
					}
				}
				if (!loreLines.isEmpty()) {
					// if (!desc.isEmpty()) {
					// 	desc.add(" ");
					// }
					desc.addAll(loreLines);
				}
			}
			attributeData.mergeFrom(TraitEffectResolver.resolveAttributeData(this, t));
		}
	}
	
	public void stampLastLocation(Location location) {
		if (location == null || location.getWorld() == null) {
			return;
		}
		lastLocationWorld = location.getWorld().getName();
		lastLocationX = location.getX();
		lastLocationY = location.getY();
		lastLocationZ = location.getZ();
	}

	public void setLastLocation(String world, Double x, Double y, Double z) {
		if (world == null || world.isBlank() || x == null || y == null || z == null) {
			clearLastLocation();
			return;
		}
		lastLocationWorld = world;
		lastLocationX = x;
		lastLocationY = y;
		lastLocationZ = z;
	}

	public void clearLastLocation() {
		lastLocationWorld = null;
		lastLocationX = null;
		lastLocationY = null;
		lastLocationZ = null;
	}

	public boolean hasLastLocation() {
		return lastLocationWorld != null && !lastLocationWorld.isBlank()
				&& lastLocationX != null && lastLocationY != null && lastLocationZ != null;
	}

	public boolean isPvpLethal() {
		return pvpLethal;
	}

	public void setPvpLethal(boolean pvpLethal) {
		this.pvpLethal = pvpLethal;
	}

	public int getPaidChangeCount(String ruleId) {
		return ruleId == null ? 0 : paidChangeCounts.getOrDefault(ruleId, 0);
	}

	public void setPaidChangeCount(String ruleId, int count) {
		if (ruleId == null) {
			return;
		}
		if (count <= 0) {
			paidChangeCounts.remove(ruleId);
		} else {
			paidChangeCounts.put(ruleId, count);
		}
	}

	public Map<String, Integer> getPaidChangeCounts() {
		return Collections.unmodifiableMap(paidChangeCounts);
	}

	public boolean hasPickedSubclass() {
		return subclassPicked;
	}

	public void setSubclassPicked(boolean subclassPicked) {
		this.subclassPicked = subclassPicked;
	}

	public int getPaidClassPicks() {
		return paidClassPicks;
	}

	public void setPaidClassPicks(int paidClassPicks) {
		this.paidClassPicks = Math.max(0, paidClassPicks);
	}

	public long getFreePathSwitchAtMs() {
		return freePathSwitchAtMs;
	}

	public void setFreePathSwitchAtMs(long freePathSwitchAtMs) {
		this.freePathSwitchAtMs = Math.max(0L, freePathSwitchAtMs);
	}

	/** Upper-case class ids, in unlock order. */
	public Set<String> getUnlockedClasses() {
		return Collections.unmodifiableSet(unlockedClasses);
	}

	/** True when the id was not unlocked before. */
	public boolean addUnlockedClass(String classId) {
		return unlockedClasses.add(classId.toUpperCase(Locale.ROOT));
	}

	/** True when the id was unlocked. */
	public boolean removeUnlockedClass(String classId) {
		return unlockedClasses.remove(classId.toUpperCase(Locale.ROOT));
	}

	/** Own skill-point pools by upper-case class id, read only. */
	public Map<String, Integer> getClassSkillPoints() {
		return Collections.unmodifiableMap(classSkillPoints);
	}

	/** The class's own skill-point total; empty when it shares the character's pool. */
	public java.util.OptionalInt getClassSkillPoints(String classId) {
		Integer total = classId == null ? null : classSkillPoints.get(classId.toUpperCase(Locale.ROOT));
		return total == null ? java.util.OptionalInt.empty() : java.util.OptionalInt.of(total);
	}

	/** Gives the class its own skill-point pool with this total (never below 0). */
	public void setClassSkillPoints(String classId, int total) {
		classSkillPoints.put(classId.toUpperCase(Locale.ROOT), Math.max(0, total));
	}

	/** Puts the class back on the character's shared pool. */
	public void removeClassSkillPoints(String classId) {
		classSkillPoints.remove(classId.toUpperCase(Locale.ROOT));
	}

	public net.tfminecraft.rpcharacters.classpick.PendingClassPick getPendingClassPick() {
		return pendingClassPick;
	}

	public void setPendingClassPick(net.tfminecraft.rpcharacters.classpick.PendingClassPick pending) {
		this.pendingClassPick = pending;
	}

	public net.tfminecraft.rpcharacters.paidchange.PendingPaidChange getPendingPaidChange() {
		return pendingPaidChange;
	}

	public void setPendingPaidChange(net.tfminecraft.rpcharacters.paidchange.PendingPaidChange pending) {
		this.pendingPaidChange = pending;
	}

	public int getStageRevision(String stageId) {
		return stageId == null ? 0 : stageRevisions.getOrDefault(stageId, 0);
	}

	public long getStageRevisionSince(String stageId) {
		return stageId == null ? 0L : stageRevisionSince.getOrDefault(stageId, 0L);
	}

	public void setStageRevision(String stageId, int revision, long sinceEpochSeconds) {
		if (stageId == null) {
			return;
		}
		stageRevisions.put(stageId, revision);
		if (sinceEpochSeconds > 0L) {
			stageRevisionSince.put(stageId, sinceEpochSeconds);
		} else {
			stageRevisionSince.remove(stageId);
		}
	}

	public Map<String, Integer> getStageRevisions() {
		return Collections.unmodifiableMap(stageRevisions);
	}

	public int getEvilRpStrikes() {
		return evilRpStrikes;
	}

	public void setEvilRpStrikes(int evilRpStrikes) {
		this.evilRpStrikes = Math.max(0, evilRpStrikes);
	}

	public long getEvilRpSessionEndsAtMs() {
		return evilRpSessionEndsAtMs;
	}

	public void setEvilRpSessionEndsAtMs(long evilRpSessionEndsAtMs) {
		this.evilRpSessionEndsAtMs = Math.max(0L, evilRpSessionEndsAtMs);
	}

	public long getLastStrikeAtMs() {
		return lastStrikeAtMs;
	}

	public void setLastStrikeAtMs(long lastStrikeAtMs) {
		this.lastStrikeAtMs = Math.max(0L, lastStrikeAtMs);
	}

	public Map<UUID, Long> getStrikesByKiller() {
		return Collections.unmodifiableMap(strikesByKillerAtMs);
	}

	public void setStrikesByKiller(Map<UUID, Long> strikes) {
		strikesByKillerAtMs.clear();
		if (strikes == null) {
			return;
		}
		for (Map.Entry<UUID, Long> entry : strikes.entrySet()) {
			if (entry.getKey() != null && entry.getValue() != null && entry.getValue() > 0L) {
				strikesByKillerAtMs.put(entry.getKey(), entry.getValue());
			}
		}
	}

	public int getFoodValue() {
		return foodValue;
	}

	public void setFoodValue(int foodValue) {
		this.foodValue = Math.max(0, Math.min(foodValue, MAX_FOOD_VALUE));
	}

	public int getDietScore() {
		return dietScore;
	}

	public void setDietScore(int dietScore) {
		this.dietScore = Math.max(0, Math.min(dietScore, MAX_DIET_SCORE));
	}

	public int getRawDietScore() {
		return rawDietScore;
	}

	public void setRawDietScore(int rawDietScore) {
		this.rawDietScore = Math.max(0, rawDietScore);
	}

	public String getLastDietTierId() {
		return lastDietTierId;
	}

	public void setLastDietTierId(String lastDietTierId) {
		this.lastDietTierId = lastDietTierId;
	}

	public String getLastLocationWorld() {
		return lastLocationWorld;
	}

	public Double getLastLocationX() {
		return lastLocationX;
	}

	public Double getLastLocationY() {
		return lastLocationY;
	}

	public Double getLastLocationZ() {
		return lastLocationZ;
	}

	/** Bukkit location if the stored world is loaded; otherwise null. */
	public Location getLastLocation() {
		if (!hasLastLocation()) {
			return null;
		}
		World world = Bukkit.getWorld(lastLocationWorld);
		if (world == null) {
			return null;
		}
		return new Location(world, lastLocationX, lastLocationY, lastLocationZ);
	}

	public Player getOwner() {
		return owner;
	}

	public void setOwner(Player owner) {
		this.owner = owner;
	}
	public List<String> getDescription(){
		return desc;
	}
	public Boolean isActive() {
		return active;
	}
	/** Persistence state; CharacterTransitions applies the corresponding gameplay changes. */
	public void setActiveState(boolean active) {
		this.active = active;
	}
	public boolean hasMMOClass() {
		return mmoClass != null;
	}
	public void setMMOClass(String s) {
		mmoClass = s == null ? null : s.toUpperCase(Locale.ROOT);
	}
	public String getMMOClass() {
		return mmoClass;
	}
	/**
	 * Apply the stored class once MMOCore has finished loading this player.
	 * Sheet refresh must not do this: attribute maps are still being filled during join.
	 *
	 * @return false when the class could not be applied yet
	 */
	public boolean applyStoredClass() {
		return syncMMOClass(false);
	}

	public void activate() {
		syncMMOClass(true);
		finishActivation();
	}
	public boolean tryActivate() {
		if (!syncMMOClass(true)) return false;
		finishActivation();
		return true;
	}
	private void finishActivation() {
		Database.log(owner, "Activated the character "+name);
		active = true;
		AttributePointService.syncOnActivate(this);
		ProfessionIntegrator.apply(owner, this);
	}
	public void deactivate() {
		if(mmoClass == null) mmoClass = net.Indyuce.mmocore.api.player.PlayerData.get(owner).getProfess().getId();
		Database.log(owner, "Deactivated the character "+name);
		active = false;
		ProfessionIntegrator.remove(owner, this);
		AttributePointService.syncOnDeactivate(this);
	}

	private boolean syncMMOClass(boolean notifyOnChange) {
		if (mmoClass == null || owner == null) {
			return true;
		}
		if (!net.tfminecraft.rpcharacters.mmocore.MmoCorePlayerReady.isReady(owner)) {
			return false;
		}
		PlayerClass playerClass = MMOCore.plugin.classManager.get(mmoClass);
		if (playerClass == null) {
			return true;
		}
		boolean alreadyOnClass = ClassService.isOnClass(owner, mmoClass);
		boolean applied = ClassService.applyClass(owner, mmoClass);
		if (applied && notifyOnChange && !alreadyOnClass) {
			Texts.info(owner, "character.class-changed", "class", playerClass.getName());
		}
		return applied;
	}
	public Status getStatus() {
		return status;
	}
	public void setStatus(Status status) {
		Database.log(owner, "Set the status of the character "+name+" to "+status.toString());
		this.status = status;
	}
	public void setRace(Race race) {
		this.race = race;
		this.missingRaceId = null;
	}
	public void setTraits(List<Trait> traits) {
		this.traits = traits;
		this.missingTraits.clear();
	}

	public void keepMissingTrait(int index, String traitId) {
		missingTraits.put(index, traitId);
	}

	public void keepMissingRace(String raceId) {
		missingRaceId = raceId;
	}

	public boolean isRaceMissing() {
		return missingRaceId != null;
	}

	/** True while a saved trait or the saved race is not loaded, so checks against them can't be trusted. */
	public boolean hasMissingContent() {
		return isRaceMissing() || !missingTraits.isEmpty();
	}

	/** Forgets a saved trait that is not loaded, with its state. */
	public boolean removeMissingTrait(String traitId) {
		if (!missingTraits.values().removeIf(id -> id.equalsIgnoreCase(traitId))) {
			return false;
		}
		removeTraitState(traitId);
		return true;
	}

	/** The race id to save: the character's own race, also while it is not loaded. */
	public String getSavedRaceId() {
		return missingRaceId != null || race == null ? missingRaceId : race.getId();
	}

	/** The trait ids to save, with those that are not loaded in their old places. */
	public List<String> getSavedTraitIds() {
		List<String> ids = new ArrayList<>();
		for (Trait trait : traits) {
			if (trait != null) {
				ids.add(trait.getId());
			}
		}
		missingTraits.forEach((index, id) -> ids.add(Math.min(index, ids.size()), id));
		return ids;
	}

	/**
	 * Takes up saved traits and the saved race that are loaded again.
	 *
	 * @return true when something came back, so the caller can {@link #update()} the character
	 */
	public boolean restoreMissing() {
		boolean restored = false;
		Race savedRace = missingRaceId == null ? null : RaceLoader.getByString(missingRaceId);
		if (savedRace != null) {
			setRace(savedRace);
			restored = true;
		}
		int stillMissing = 0;
		for (Map.Entry<Integer, String> entry : new ArrayList<>(missingTraits.entrySet())) {
			Trait trait = TraitLoader.getByString(entry.getValue());
			if (trait == null) {
				stillMissing++;
				continue;
			}
			missingTraits.remove(entry.getKey());
			traits.add(Math.min(entry.getKey() - stillMissing, traits.size()), trait);
			restored = true;
		}
		if (restored) {
			ensureTraitStateDefaults();
			if (!Boolean.TRUE.equals(active)) {
				removeExpiredDurationTraits(System.currentTimeMillis());
			}
		}
		return restored;
	}
	public void setAttributeData(AttributeData attributeData) {
		this.attributeData = attributeData;
	}
	public Race getRace() {
		return race;
	}
	public void removeTrait(Trait t) {
		for(int i = 0; i<traits.size(); i++) {
			Trait trait = traits.get(i);
			if(trait.equals(t)) {
				if(active) Database.log(owner, "-"+t.getId()+" ("+name+")");
				traits.remove(i);
				removeTraitState(t.getId());
				return;
			}
		}
	}
	public void addTrait(Trait t) {
		if(active) Database.log(owner, "+"+t.getId()+" ("+name+")");
		removeMissingTrait(t.getId());
		this.traits.add(t);
		initializeTraitState(t);
	}
	public List<Trait> getTraits() {
		return traits;
	}

	public TraitInstanceState getTraitState(String traitId) {
		if (traitId == null) {
			return null;
		}
		return traitState.get(normalizeTraitStateKey(traitId));
	}

	public long getDurationRemainingMs(String traitId) {
		TraitInstanceState state = getTraitState(traitId);
		return state != null && state.hasDuration() ? state.getDurationRemainingMs() : -1L;
	}

	public void setDurationRemainingMs(String traitId, long durationRemainingMs) {
		if (traitId == null) {
			return;
		}
		traitState.computeIfAbsent(normalizeTraitStateKey(traitId), ignored -> new TraitInstanceState())
				.setDurationRemainingMs(Math.max(0L, durationRemainingMs));
	}

	public void setDurationExpiresAtMs(String traitId, long expiresAtMs) {
		if (traitId == null) {
			return;
		}
		traitState.computeIfAbsent(normalizeTraitStateKey(traitId), ignored -> new TraitInstanceState())
				.setExpiresAtMs(Math.max(0L, expiresAtMs));
	}

	/**
	 * Drops duration traits whose time ran out, for characters the healing tick does not see (inactive ones).
	 *
	 * @return true when a trait was removed, so the caller can {@link #update()} the character
	 */
	public boolean removeExpiredDurationTraits(long nowMs) {
		boolean removed = false;
		for (Trait trait : new ArrayList<>(traits)) {
			if (trait == null || !trait.hasDuration()) {
				continue;
			}
			TraitInstanceState state = getTraitState(trait.getId());
			if (state != null && state.hasDuration() && state.getDurationRemainingMs(nowMs) == 0L) {
				traits.remove(trait);
				removeTraitState(trait.getId());
				removed = true;
			}
		}
		return removed;
	}

	public double getFuel(String traitId) {
		TraitInstanceState state = getTraitState(traitId);
		return state != null && state.hasFuel() ? state.getFuel() : -1D;
	}

	public void setFuel(String traitId, double fuel) {
		if (traitId == null) {
			return;
		}
		traitState.computeIfAbsent(normalizeTraitStateKey(traitId), ignored -> new TraitInstanceState())
				.setFuel(Math.max(0D, fuel));
	}

	public boolean isSecondLimb(String traitId) {
		TraitInstanceState state = getTraitState(traitId);
		return state != null && state.isSecondLimb();
	}

	public void markSecondLimb(String traitId) {
		if (traitId == null) {
			return;
		}
		traitState.computeIfAbsent(normalizeTraitStateKey(traitId), ignored -> new TraitInstanceState())
				.setSecondLimb(true);
	}

	public void removeTraitState(String traitId) {
		if (traitId == null) {
			return;
		}
		traitState.remove(normalizeTraitStateKey(traitId));
	}

	public Map<String, TraitInstanceState> getTraitStateMap() {
		return Collections.unmodifiableMap(traitState);
	}

	public void initializeTraitState(Trait trait) {
		if (trait == null) {
			return;
		}
		String traitId = trait.getId();
		if (trait.hasDuration()) {
			setDurationRemainingMs(traitId, trait.getDurationMs());
		}
		if (trait.hasFuelTemplate() && trait.getFuelCapacity() > 0D) {
			setFuel(traitId, trait.getFuelCapacity());
		}
	}

	public void ensureTraitStateDefaults() {
		for (Trait trait : traits) {
			if (trait == null || trait.getId() == null) {
				continue;
			}
			String traitId = trait.getId();
			if (trait.hasDuration() && getDurationRemainingMs(traitId) < 0L) {
				setDurationRemainingMs(traitId, trait.getDurationMs());
			}
			if (trait.hasFuelTemplate() && trait.getFuelCapacity() > 0D && getFuel(traitId) < 0D) {
				setFuel(traitId, trait.getFuelCapacity());
			}
		}
		clearOrphanTraitState();
	}

	public void clearOrphanTraitState() {
		Set<String> owned = new LinkedHashSet<>();
		for (Trait trait : traits) {
			if (trait != null && trait.getId() != null) {
				owned.add(normalizeTraitStateKey(trait.getId()));
			}
		}
		for (String id : missingTraits.values()) {
			owned.add(normalizeTraitStateKey(id));
		}
		traitState.keySet().removeIf(key -> !owned.contains(key));
	}

	private static String normalizeTraitStateKey(String traitId) {
		return traitId.trim().toLowerCase(Locale.ROOT);
	}

	public AttributeData getAttributeData() {
		return attributeData;
	}
	public String getId() {
		return id;
	}
	public void setId(String id) {
		this.id = id;
	}
	public String getName() {
		return name;
	}
	public void setName(String name) {
		if (name == null || name.isBlank()) {
			this.name = null;
			return;
		}
		this.name = ClueFormatter.stripColor(name).trim();
	}

	public String getSlug() {
		return slug;
	}

	public void setSlug(String slug) {
		this.slug = slug;
	}

	public boolean isMailListed() {
		return mailListed;
	}

	public void setMailListed(boolean mailListed) {
		this.mailListed = mailListed;
	}

	public boolean isHidden() {
		return hidden;
	}

	public void setHidden(boolean hidden) {
		this.hidden = hidden;
	}

	public boolean isPrisonSwitch() {
		return prisonSwitch;
	}

	public void setPrisonSwitch(boolean prisonSwitch) {
		this.prisonSwitch = prisonSwitch;
	}

	public Map<String, net.tfminecraft.rpcharacters.kit.KitStatus> getKitStatuses() {
		return kitStatuses;
	}

	public net.tfminecraft.rpcharacters.kit.KitStatus getKitStatus(String kitId) {
		if (kitId == null || kitId.isBlank()) {
			return null;
		}
		return kitStatuses.get(kitId.trim().toLowerCase(java.util.Locale.ROOT));
	}

	/** Legacy: starter kit status. */
	public net.tfminecraft.rpcharacters.kit.KitStatus getKitStatus() {
		return getKitStatus(net.tfminecraft.rpcharacters.loaders.KitLoader.DEFAULT_KIT_ID);
	}

	public void setKitStatus(String kitId, net.tfminecraft.rpcharacters.kit.KitStatus status) {
		if (kitId == null || kitId.isBlank()) {
			return;
		}
		String id = kitId.trim().toLowerCase(java.util.Locale.ROOT);
		if (status == null) {
			kitStatuses.remove(id);
		} else {
			kitStatuses.put(id, status);
		}
	}

	/** Legacy: set starter kit status. */
	public void setKitStatus(net.tfminecraft.rpcharacters.kit.KitStatus kitStatus) {
		setKitStatus(net.tfminecraft.rpcharacters.loaders.KitLoader.DEFAULT_KIT_ID, kitStatus);
	}

	public Map<String, net.tfminecraft.rpcharacters.kit.KitCustomiseData> getKitCustomisations() {
		return kitCustomisations;
	}

	public void putKitCustomise(net.tfminecraft.rpcharacters.kit.KitCustomiseData data) {
		if (data == null || data.getKitKey() == null || data.getKitKey().isBlank()) {
			return;
		}
		kitCustomisations.put(data.getKitKey().toLowerCase(Locale.ROOT), data);
	}

	public void removeKitCustomise(String kitKey) {
		if (kitKey == null || kitKey.isBlank()) {
			return;
		}
		kitCustomisations.remove(kitKey.trim().toLowerCase(java.util.Locale.ROOT));
	}

	public String getAlias() {
		return alias;
	}

	public void setAlias(String alias) {
		if (alias == null || alias.isBlank()) {
			this.alias = null;
			return;
		}
		this.alias = ClueFormatter.stripColor(alias);
	}

	public void clearAlias() {
		this.alias = null;
	}

	public NameColour getNameColour() {
		return nameColour;
	}

	public void setNameColour(NameColour nameColour) {
		this.nameColour = nameColour;
	}

	public boolean isNameColourStaffOverride() {
		return nameColourStaffOverride;
	}

	public void setNameColourStaffOverride(boolean nameColourStaffOverride) {
		this.nameColourStaffOverride = nameColourStaffOverride;
	}

	public String getGender() {
		return gender;
	}

	public void setGender(String gender) {
		this.gender = gender;
	}

	public String getPersonaDescription() {
		return personaDescription;
	}

	public void setPersonaDescription(String personaDescription) {
		this.personaDescription = personaDescription;
	}

	public String getBirthday() {
		return birthday;
	}

	public void setBirthday(String birthday) {
		if (birthday == null || birthday.isBlank()) {
			this.birthday = null;
			return;
		}
		this.birthday = birthday.trim();
	}

	public String getEffectiveDisplayPlain() {
		String effective = alias != null && !alias.isBlank() ? alias : name;
		if (effective == null) {
			return "";
		}
		return ClueFormatter.stripColor(effective);
	}

	public void modify(String type, String value) {
		modify(type, value, true);
	}

	public void modify(String type, String value, boolean affect) {
		if (type.equalsIgnoreCase("name")) {
			if (affect) {
				setName(value);
			}
		} else if (type.equalsIgnoreCase("race")) {
			Race newRace = RaceLoader.getByString(value);
			if (affect && newRace != null) {
				setRace(newRace);
			}
		}
	}

	/**
	 * Required player-authored clue count for this character.
	 * Uses the highest matching trait override (not additive), capped by max-clues.
	 */
	public int getCluesNeeded() {
		int needed = Cache.defaultCluesRequired;
		if (hasAnyEvilTrait()) {
			needed = Math.max(needed, Cache.evilCluesRequired);
		}
		for (Trait trait : traits) {
			Integer override = Cache.traitClueOverrides.get(trait.getId().toLowerCase(Locale.ROOT));
			if (override != null && override > needed) {
				needed = override;
			}
		}
		return Math.min(needed, Cache.maxClues);
	}

	private boolean hasAnyEvilTrait() {
		for (Trait trait : traits) {
			if (trait.getTraitData() != null && "evil".equalsIgnoreCase(trait.getTraitData().getKey())) {
				return true;
			}
		}
		return false;
	}

	/** Whether this character has enough player clues to satisfy {@link #getCluesNeeded()}. */
	public boolean hasEnoughClues() {
		return playerClues.size() >= getCluesNeeded();
	}

	public List<String> getPlayerClues() {
		return Collections.unmodifiableList(playerClues);
	}

	public boolean canAddClue() {
		return playerClues.size() < Cache.maxClues;
	}

	public ClueAddResult addPlayerClue(String raw) {
		if (!canAddClue()) return ClueAddResult.AT_MAX;

		String plain = ClueFormatter.stripColor(raw);
		if (plain.length() < Cache.clueMinLength) return ClueAddResult.TOO_SHORT;
		if (plain.length() > Cache.clueMaxLength) return ClueAddResult.TOO_LONG;

		String formatted = ClueFormatter.format(raw);
		for (String existing : playerClues) {
			if (ClueFormatter.stripColor(existing).equalsIgnoreCase(plain)) {
				return ClueAddResult.DUPLICATE;
			}
		}

		playerClues.add(formatted);
		Database.log(owner, "Added clue to " + name + ": " + plain);
		return ClueAddResult.SUCCESS;
	}

	public boolean removePlayerClue(int index) {
		if (index < 0 || index >= playerClues.size()) return false;
		String removed = ClueFormatter.stripColor(playerClues.remove(index));
		Database.log(owner, "Removed clue from " + name + ": " + removed);
		return true;
	}

	public String getClueAddErrorMessage(ClueAddResult result) {
		switch (result) {
			case AT_MAX:
				return Texts.errorText("character.cannot-more-than-clues", "max", Cache.maxClues);
			case TOO_SHORT:
			case TOO_LONG:
				return ClueFormatter.lengthRangeMessage();
			case DUPLICATE:
				return Texts.errorText("character.already-clue-like");
			default:
				return null;
		}
	}

	public int getCreatedAtEpochSeconds() {
		return createdAtEpochSeconds;
	}

	public void setCreatedAtEpochSeconds(int createdAtEpochSeconds) {
		this.createdAtEpochSeconds = Math.max(0, createdAtEpochSeconds);
	}

	public int getAgeSeconds() {
		if (createdAtEpochSeconds <= 0) {
			return 0;
		}
		long age = Instant.now().getEpochSecond() - createdAtEpochSeconds;
		return (int) Math.max(0L, age);
	}

	public int getOnlinePlaytimeSeconds() {
		return onlinePlaytimeSeconds;
	}

	public void setOnlinePlaytimeSeconds(int onlinePlaytimeSeconds) {
		this.onlinePlaytimeSeconds = Math.max(0, onlinePlaytimeSeconds);
	}

	public void addOnlinePlaytimeSeconds(int seconds) {
		if (seconds <= 0) {
			return;
		}
		long sum = (long) onlinePlaytimeSeconds + seconds;
		this.onlinePlaytimeSeconds = (int) Math.min(Integer.MAX_VALUE, sum);
	}

	public boolean isArcanumRolled() {
		return arcanumRolled;
	}

	public void setArcanumRolled(boolean arcanumRolled) {
		this.arcanumRolled = arcanumRolled;
	}

	public Map<String, Integer> getConversationCounts() {
		return conversationCounts;
	}

	public void setConversationCounts(Map<String, Integer> conversationCounts) {
		this.conversationCounts = conversationCounts != null ? new HashMap<>(conversationCounts) : new HashMap<>();
	}

	public Map<String, Long> getConversationLastAtMs() {
		return conversationLastAtMs;
	}

	public void setConversationLastAtMs(Map<String, Long> conversationLastAtMs) {
		this.conversationLastAtMs = conversationLastAtMs != null ? new HashMap<>(conversationLastAtMs) : new HashMap<>();
	}

	public int getConversationCount(String otherCharacterId) {
		if (otherCharacterId == null) {
			return 0;
		}
		return conversationCounts.getOrDefault(otherCharacterId, 0);
	}

	public boolean canCountConversationWith(RPCharacter other, long nowMs) {
		if (other == null) {
			return false;
		}
		Long lastAt = conversationLastAtMs.get(other.getId());
		if (lastAt == null) {
			return true;
		}
		long cooldownMs = Cache.conversationPairCooldownHours * 60L * 60L * 1000L;
		return nowMs - lastAt >= cooldownMs;
	}

	public void recordConversationWith(RPCharacter other, long nowMs) {
		if (other == null) {
			return;
		}
		String otherId = other.getId();
		conversationCounts.put(otherId, getConversationCount(otherId) + 1);
		conversationLastAtMs.put(otherId, nowMs);
	}

	public List<String> getProfessionUpgrades() {
		return Collections.unmodifiableList(new ArrayList<>(professionUpgrades));
	}

	public void setProfessionUpgrades(List<String> upgradeIds) {
		professionUpgrades.clear();
		if (upgradeIds != null) {
			for (String upgradeId : upgradeIds) {
				if (upgradeId != null && !upgradeId.isBlank()) {
					professionUpgrades.add(upgradeId);
				}
			}
		}
	}

	public boolean hasProfessionUpgrade(String upgradeId) {
		return upgradeId != null && professionUpgrades.contains(upgradeId);
	}

	public void addProfessionUpgrade(String upgradeId) {
		if (upgradeId != null && !upgradeId.isBlank()) {
			professionUpgrades.add(upgradeId);
		}
	}

	public void removeProfessionUpgrade(String upgradeId) {
		professionUpgrades.remove(upgradeId);
	}

	public void clearProfessionUpgrades() {
		professionUpgrades.clear();
	}

	public List<ProfessionUpgradeDefinition> resolveProfessionUpgrades() {
		List<ProfessionUpgradeDefinition> resolved = new ArrayList<>();
		for (String upgradeId : professionUpgrades) {
			ProfessionUpgradeDefinition upgrade = ProfessionRegistry.getUpgrade(upgradeId);
			if (upgrade != null) {
				resolved.add(upgrade);
			}
		}
		return resolved;
	}

	public Map<String, Integer> getForfeitedProfessionPoints() {
		return Collections.unmodifiableMap(forfeitedProfessionPoints);
	}

	public void setForfeitedProfessionPoints(Map<String, Integer> points) {
		points = points == null ? null : new HashMap<>(points);
		forfeitedProfessionPoints.clear();
		if (points != null) {
			for (Map.Entry<String, Integer> entry : points.entrySet()) {
				addForfeitedProfessionPoints(entry.getKey(), entry.getValue() != null ? entry.getValue() : 0);
			}
		}
	}

	public void addForfeitedProfessionPoints(String professionId, int amount) {
		if (professionId == null || professionId.isBlank() || amount <= 0) {
			return;
		}
		forfeitedProfessionPoints.merge(professionId.toLowerCase(Locale.ROOT), amount, Integer::sum);
	}

	public void clearForfeitedProfessionPoints() {
		forfeitedProfessionPoints.clear();
	}

	/** Removes a held upgrade without giving its cost back to the profession's free points. */
	public void forfeitProfessionUpgrade(ProfessionUpgradeDefinition upgrade) {
		if (upgrade == null || !professionUpgrades.remove(upgrade.getId())) {
			return;
		}
		addForfeitedProfessionPoints(upgrade.getProfessionId(), upgrade.getCost());
	}

	/** Held upgrade costs plus forfeited points; what the profession's lifetime points pay for. */
	public int getSpentPointsOnProfession(String professionId) {
		int spent = professionId != null ? forfeitedProfessionPoints.getOrDefault(professionId.toLowerCase(Locale.ROOT), 0) : 0;
		for (ProfessionUpgradeDefinition upgrade : resolveProfessionUpgrades()) {
			if (upgrade.getProfessionId().equalsIgnoreCase(professionId)) {
				spent += upgrade.getCost();
			}
		}
		return spent;
	}

	public int getTotalSpentPoints() {
		int spent = 0;
		for (ProfessionUpgradeDefinition upgrade : resolveProfessionUpgrades()) {
			spent += upgrade.getCost();
		}
		return spent;
	}

	public net.tfminecraft.rpcharacters.progress.CharacterProgress getProgress() {
		return progress;
	}

	public void setProgress(net.tfminecraft.rpcharacters.progress.CharacterProgress progress) {
		this.progress = progress;
	}

	public Map<String, Integer> getExtraAttributeAllocation() {
		return Collections.unmodifiableMap(extraAttributeAllocation);
	}

	public void setExtraAttributeAllocation(Map<String, Integer> allocation) {
		allocation = allocation == null ? null : new HashMap<>(allocation);
		extraAttributeAllocation.clear();
		if (allocation != null) {
			for (Map.Entry<String, Integer> entry : allocation.entrySet()) {
				if (entry.getKey() != null && entry.getValue() != null && entry.getValue() > 0) {
					extraAttributeAllocation.put(entry.getKey().toLowerCase(Locale.ROOT), entry.getValue());
				}
			}
		}
	}

	public int getCreationBaseAmount(String attributeId) {
		if (attributeId == null || attributeData == null) {
			return 0;
		}
		return attributeData.getAmount(new AttributeModifier(attributeId, 0));
	}

	public int getSpentExtraAttributePoints() {
		long spent = 0;
		for (int amount : extraAttributeAllocation.values()) {
			spent += amount;
		}
		return (int) Math.min(Integer.MAX_VALUE, spent);
	}

	/** Player head for this character (wardrobe / owner). See {@link CharacterSkull}. */
	public ItemStack getSkull() {
		return CharacterSkull.of(this);
	}
}
