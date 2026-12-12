package net.tfminecraft.rpcharacters.grave;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.entity.Player;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.util.io.BukkitObjectInputStream;
import org.bukkit.util.io.BukkitObjectOutputStream;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.body.CharacterBodies;

public final class GraveManager {

	private static final GraveManager INSTANCE = new GraveManager();
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final int SEARCH_RADIUS = 2;
	private static final List<int[]> SEARCH_OFFSETS = searchOffsets(SEARCH_RADIUS);

	private final Map<UUID, Grave> byId = new ConcurrentHashMap<>();
	private final Map<String, Grave> byBlock = new ConcurrentHashMap<>();

	private GraveManager() {}

	public static GraveManager get() {
		return INSTANCE;
	}

	public Grave getAt(Block block) {
		if (block == null) {
			return null;
		}
		// Hopper moves call this for every transfer. A snapshot copies the whole chest
		// inventory just to read one tag, so read the live block entity instead.
		if (block.getState(false) instanceof TileState tile) {
			String raw = tile.getPersistentDataContainer().get(GraveKeys.graveId(), GraveKeys.GRAVE_ID_TYPE);
			if (raw != null && !raw.isBlank()) {
				try {
					Grave tagged = byId.get(UUID.fromString(raw));
					if (tagged != null && tagged.getBlockLocation() != null
							&& blockKey(block).equals(blockKey(tagged.getBlockLocation()))) {
						return tagged;
					}
				} catch (IllegalArgumentException ignored) {
				}
			}
		}
		return byBlock.get(blockKey(block));
	}

	public Grave getById(UUID id) {
		return id != null ? byId.get(id) : null;
	}

	public boolean isGrave(Block block) {
		return getAt(block) != null;
	}

	public Grave findNewestByOwner(UUID ownerId) {
		if (ownerId == null) {
			return null;
		}
		Grave newest = null;
		for (Grave grave : byId.values()) {
			if (!grave.isOwner(ownerId)) {
				continue;
			}
			if (newest == null || grave.getCreated() > newest.getCreated()) {
				newest = grave;
			}
		}
		return newest;
	}

	public List<Grave> getGravesNear(Location center, double radius) {
		List<Grave> result = new ArrayList<>();
		if (center == null || center.getWorld() == null || !Double.isFinite(radius) || radius <= 0.0) {
			return result;
		}
		double radiusSq = radius * radius;
		World world = center.getWorld();
		for (Grave grave : byId.values()) {
			Location loc = grave.getBlockLocation();
			if (loc == null || loc.getWorld() == null || !loc.getWorld().equals(world)) {
				continue;
			}
			if (!loc.getChunk().isLoaded()) {
				continue;
			}
			if (center.distanceSquared(loc) > radiusSq) {
				continue;
			}
			if (!isGraveBlockPresent(grave)) {
				continue;
			}
			result.add(grave);
		}
		return result;
	}

	public boolean isGraveBlockPresent(Grave grave) {
		if (grave == null) {
			return false;
		}
		Location loc = grave.getBlockLocation();
		if (loc == null || loc.getWorld() == null) {
			return false;
		}
		return loc.getBlock().getType() == GraveLoader.getMaterial();
	}

	public void register(Grave grave) {
		if (grave == null || grave.getId() == null) {
			return;
		}
		byId.put(grave.getId(), grave);
		// The same Grave object can move before registration; its old Location is no longer available.
		byBlock.entrySet().removeIf(entry -> grave.getId().equals(entry.getValue().getId()));
		if (grave.getBlockLocation() != null) {
			byBlock.put(blockKey(grave.getBlockLocation()), grave);
		}
	}

	public void unregister(Grave grave) {
		if (grave == null) {
			return;
		}
		byId.remove(grave.getId(), grave);
		byBlock.entrySet().removeIf(entry -> entry.getValue() == grave);
	}

	public void applyPdc(Block block, Grave grave) {
		if (block == null || grave == null || !(block.getState() instanceof TileState tile)) {
			return;
		}
		PersistentDataContainer pdc = tile.getPersistentDataContainer();
		pdc.set(GraveKeys.graveId(), GraveKeys.GRAVE_ID_TYPE, grave.getId().toString());
		tile.update();
	}

	public void save(Grave grave) {
		trySave(grave);
	}

	public boolean trySave(Grave grave) {
		if (grave == null) {
			return false;
		}
		register(grave);
		Location loc = grave.getBlockLocation();
		if (loc != null && loc.getWorld() != null) {
			applyPdc(loc.getBlock(), grave);
		}
		File file = fileFor(grave.getId());
		file.getParentFile().mkdirs();
		Path staged = null;
		try {
			// Encode the complete record before touching the previous on-disk contents.
			String contents = GSON.toJson(toRecord(grave));
			Path target = file.toPath().toAbsolutePath();
			staged = Files.createTempFile(target.getParent(), ".grave-", ".tmp");
			Files.writeString(staged, contents, StandardCharsets.UTF_8);
			Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			return true;
		} catch (Exception e) {
			if (staged != null) {
				try {
					Files.deleteIfExists(staged);
				} catch (IOException cleanupFailure) {
					e.addSuppressed(cleanupFailure);
				}
			}
			RPCharacters.plugin.getLogger().warning("Could not save grave " + grave.getId() + ": " + e.getMessage());
			return false;
		}
	}

	public void saveAll() {
		for (Grave grave : new ArrayList<>(byId.values())) {
			save(grave);
		}
	}

	public void loadAll() {
		byId.clear();
		byBlock.clear();
		File folder = gravesFolder();
		if (!folder.isDirectory()) {
			return;
		}
		File[] files = folder.listFiles((dir, name) -> name.endsWith(".json"));
		if (files == null) {
			return;
		}
		for (File file : files) {
			try (FileReader reader = new FileReader(file, StandardCharsets.UTF_8)) {
				GraveRecord record = GSON.fromJson(reader, GraveRecord.class);
				Grave grave = fromRecord(record);
				if (grave == null) {
					continue;
				}
				register(grave);
				GraveVisualManager.cleanupLegacyHologram(grave);
			} catch (Exception e) {
				RPCharacters.plugin.getLogger().warning("Could not load grave file " + file.getName() + ": " + e.getMessage());
			}
		}
	}

	public Grave spawn(Player victim, Block chestBlock, UUID killer, String killerDisplay, int experience,
			boolean protect, ItemStack[] storage, ItemStack[] armor, ItemStack offhand, List<ItemStack> extras) {
		if (victim == null || chestBlock == null) {
			return null;
		}
		chestBlock.getChunk().load();
		org.bukkit.block.BlockState previous = chestBlock.getState();
		Material material = GraveLoader.getMaterial();
		chestBlock.setType(material, false);
		if (chestBlock.getType() != material) {
			return null;
		}

		Grave grave = new Grave(UUID.randomUUID(), victim.getUniqueId(), chestBlock.getLocation());
		CharacterBodies bodies = RPCharacters.getCharacterBodies();
		if (bodies != null) {
			// Permadeath can end the ready session before the dying body leaves the world.
			UUID character = bodies.liveCharacter(victim);
			grave.setCharacterOwner(character != null ? character : Grave.UNKNOWN_CHARACTER);
		}
		grave.setKiller(killer);
		grave.setKillerDisplay(killerDisplay);
		grave.setProtected(protect);
		grave.setLocked(true);
		grave.setExperience(experience);
		copyInto(grave, storage, armor, offhand, extras);

		if (!trySave(grave)) {
			unregister(grave);
			previous.update(true, false);
			return null;
		}
		return grave;
	}

	public Block findChestBlock(Player player, Location deathLocation) {
		if (deathLocation != null && deathLocation.getWorld() != null) {
			deathLocation = boundedHeight(deathLocation);
			Block atDeath = deathLocation.getBlock();
			if (isWaterLike(atDeath)) {
				Block placed = pickPlaceable(atDeath);
				if (placed != null) {
					return placed;
				}
			} else {
				Block support = findColumnSupport(deathLocation);
				if (support != null) {
					if (isWaterLike(support)) {
						Block placed = pickPlaceable(support);
						if (placed != null) {
							return placed;
						}
					} else {
						Block placed = pickOnSolid(support);
						if (placed != null) {
							return placed;
						}
					}
				}
			}
		}
		Location cached = LastSolidTracker.get().getLastSolid(player);
		if (cached != null && cached.getWorld() != null) {
			Block placed = pickOnSolid(boundedHeight(cached).getBlock());
			if (placed != null) {
				return placed;
			}
		}
		return findLastResort(deathLocation);
	}

	private static Location boundedHeight(Location location) {
		Location bounded = location.clone();
		bounded.setY(Math.max(location.getWorld().getMinHeight(),
				Math.min(location.getWorld().getMaxHeight() - 1, location.getY())));
		return bounded;
	}

	private Block findLastResort(Location deathLocation) {
		if (deathLocation == null || deathLocation.getWorld() == null) {
			return null;
		}
		World world = deathLocation.getWorld();
		Block deathBlock = deathLocation.getBlock();
		int x = deathBlock.getX();
		int y = deathBlock.getY();
		int z = deathBlock.getZ();

		Block air = findAirAbove(world, x, z, y);
		if (air != null) {
			air.getChunk().load();
			return air;
		}

		Block inChunk = findAirInChunk(world, x, z, y);
		if (inChunk != null) {
			inChunk.getChunk().load();
			return inChunk;
		}

		if (!isGrave(deathBlock) && !hasStoredItems(deathBlock)) {
			deathBlock.getChunk().load();
			return deathBlock;
		}
		return null;
	}

	private Block findAirAbove(World world, int x, int z, int startY) {
		int maxY = world.getMaxHeight() - 1;
		for (int y = startY; y <= maxY; y++) {
			Block block = world.getBlockAt(x, y, z);
			if (isAirGraveSpot(block)) {
				return block;
			}
		}
		return null;
	}

	private Block findAirInChunk(World world, int originX, int originZ, int startY) {
		int minX = (originX >> 4) << 4;
		int minZ = (originZ >> 4) << 4;
		int maxY = world.getMaxHeight() - 1;
		for (int x = minX; x < minX + 16; x++) {
			for (int z = minZ; z < minZ + 16; z++) {
				if (x == originX && z == originZ) {
					continue;
				}
				for (int y = startY; y <= maxY; y++) {
					Block block = world.getBlockAt(x, y, z);
					if (isAirGraveSpot(block)) {
						return block;
					}
				}
			}
		}
		return null;
	}

	private boolean isAirGraveSpot(Block block) {
		return block != null && !isGrave(block) && block.getType().isAir();
	}

	private static void copyInto(Grave grave, ItemStack[] storage, ItemStack[] armor, ItemStack offhand,
			List<ItemStack> extras) {
		if (storage != null) {
			for (int i = 0; i < Grave.STORAGE_SLOTS && i < storage.length; i++) {
				grave.setItem(i, storage[i] != null ? storage[i].clone() : null);
			}
		}
		if (armor != null) {
			for (int i = 0; i < Grave.ARMOR_SLOTS && i < armor.length; i++) {
				grave.setItem(Grave.STORAGE_SLOTS + i, armor[i] != null ? armor[i].clone() : null);
			}
		}
		grave.setItem(Grave.STORAGE_SLOTS + Grave.ARMOR_SLOTS, offhand != null ? offhand.clone() : null);
		if (extras != null) {
			for (ItemStack extra : extras) {
				grave.addExtra(extra);
			}
		}
	}

	private static Block findColumnSupport(Location deathLocation) {
		World world = deathLocation.getWorld();
		int minY = world.getMinHeight();
		Block current = deathLocation.getBlock();
		for (int y = current.getY(); y >= minY; y--) {
			Block block = world.getBlockAt(current.getX(), y, current.getZ());
			if (isWaterLike(block) || block.getType().isSolid()) {
				return block;
			}
		}
		return null;
	}

	private Block pickOnSolid(Block ground) {
		Block above = ground.getY() + 1 < ground.getWorld().getMaxHeight() ? ground.getRelative(0, 1, 0) : null;
		if (canPlace(above)) {
			above.getChunk().load();
			return above;
		}
		if (canPlace(ground)) {
			ground.getChunk().load();
			return ground;
		}
		return pickPlaceable(ground);
	}

	private Block pickPlaceable(Block preferred) {
		if (canPlace(preferred)) {
			preferred.getChunk().load();
			return preferred;
		}
		Block nearby = searchNearby(preferred);
		if (nearby != null) {
			nearby.getChunk().load();
		}
		return nearby;
	}

	private static boolean isWaterLike(Block block) {
		Material type = block.getType();
		return type == Material.WATER || type == Material.BUBBLE_COLUMN;
	}

	private Block searchNearby(Block origin) {
		World world = origin.getWorld();
		for (int[] offset : SEARCH_OFFSETS) {
			int y = origin.getY() + offset[1];
			if (y < world.getMinHeight() || y >= world.getMaxHeight()) continue;
			Block candidate = world.getBlockAt(origin.getX() + offset[0], origin.getY() + offset[1],
					origin.getZ() + offset[2]);
			if (canPlace(candidate)) {
				return candidate;
			}
		}
		return null;
	}

	/** Nearest first, so the grave lands next to the death spot rather than in a far corner. */
	static List<int[]> searchOffsets(int radius) {
		List<int[]> offsets = new ArrayList<>();
		for (int dy = 0; dy <= 1; dy++) {
			for (int dx = -radius; dx <= radius; dx++) {
				for (int dz = -radius; dz <= radius; dz++) {
					if (dx != 0 || dy != 0 || dz != 0) {
						offsets.add(new int[] { dx, dy, dz });
					}
				}
			}
		}
		offsets.sort(Comparator.comparingInt(o -> o[0] * o[0] + o[1] * o[1] + o[2] * o[2]));
		return offsets;
	}

	private boolean canPlace(Block block) {
		if (block == null) {
			return false;
		}
		if (isGrave(block) || hasStoredItems(block)) {
			return false;
		}
		Material type = block.getType();
		if (type == Material.LAVA) {
			return false;
		}
		if (type == GraveLoader.getMaterial()) {
			return true;
		}
		if (type.isAir()) {
			return true;
		}
		return !type.isSolid();
	}

	private static boolean hasStoredItems(Block block) {
		return block.getState() instanceof InventoryHolder holder && !holder.getInventory().isEmpty();
	}

	public void despawn(Grave grave) {
		if (grave == null) {
			return;
		}
		GraveVisualManager.get().removeGrave(grave.getId());
		GraveVisualManager.cleanupLegacyHologram(grave);
		Location loc = grave.getBlockLocation();
		if (loc != null && loc.getWorld() != null) {
			Block block = loc.getBlock();
			if (block.getType() == GraveLoader.getMaterial()) {
				block.setType(Material.AIR, false);
			}
		}
		unregister(grave);
		File file = fileFor(grave.getId());
		if (file.exists() && !file.delete()) {
			RPCharacters.plugin.getLogger().warning("Could not delete grave file " + file.getName());
		}
	}

	public boolean removeIfEmpty(Grave grave) {
		if (grave == null || !grave.isEmpty()) {
			return false;
		}
		despawn(grave);
		return true;
	}

	public boolean isExpired(Grave grave) {
		return GraveExpiryLogic.isExpired(
				grave != null ? grave.getCreated() : 0L,
				System.currentTimeMillis(),
				GraveLoader.getExpireSeconds());
	}

	public void expireGrave(Grave grave) {
		if (grave == null) {
			return;
		}
		Location loc = grave.getBlockLocation();
		if (loc == null || loc.getWorld() == null) {
			despawn(grave);
			return;
		}
		GraveChunkForceLoad.withForcedChunk(loc, () -> {
			if (!grave.isEmpty()) {
				Location dropAt = GraveRecover.graveOverflowLocation(grave);
				if (dropAt != null) {
					GraveLootDrop.dropAllToWorld(grave, dropAt);
				}
			}
			despawn(grave);
		});
	}

	public void expireOverdue() {
		if (GraveLoader.getExpireSeconds() <= 0) {
			return;
		}
		for (Grave grave : new ArrayList<>(byId.values())) {
			if (isExpired(grave)) {
				expireGrave(grave);
			}
		}
	}

	public void tickExpiry() {
		expireOverdue();
	}

	public static String blockKey(Block block) {
		return block.getWorld().getUID() + ":" + block.getX() + ":" + block.getY() + ":" + block.getZ();
	}

	public static String blockKey(Location location) {
		if (location == null || location.getWorld() == null) {
			return "";
		}
		return location.getWorld().getUID() + ":" + location.getBlockX() + ":" + location.getBlockY()
				+ ":" + location.getBlockZ();
	}

	private static File gravesFolder() {
		return new File(RPCharacters.plugin.getDataFolder(), "graves");
	}

	private static File fileFor(UUID id) {
		return new File(gravesFolder(), id.toString() + ".json");
	}

	private static GraveRecord toRecord(Grave grave) throws IOException {
		GraveRecord record = new GraveRecord();
		record.id = grave.getId().toString();
		record.owner = grave.getOwner() != null ? grave.getOwner().toString() : null;
		record.characterOwner = grave.getCharacterOwner() != null ? grave.getCharacterOwner().toString() : null;
		record.killer = grave.getKiller() != null ? grave.getKiller().toString() : null;
		record.killerDisplay = grave.getKillerDisplay();
		record.protect = grave.isProtected();
		record.locked = grave.isLocked();
		record.killerOnly = grave.isKillerOnly() ? Boolean.TRUE : null;
		record.pvePermakill = grave.isPvePermakill() ? Boolean.TRUE : null;
		record.ownerFactionId = grave.getOwnerFactionId();
		record.ownerGuildId = grave.getOwnerGuildId();
		record.created = grave.getCreated();
		record.experience = grave.getExperience();
		record.hologramUuid = null;
		Location loc = grave.getBlockLocation();
		if (loc != null && loc.getWorld() != null) {
			record.world = loc.getWorld().getUID().toString();
			record.x = loc.getBlockX();
			record.y = loc.getBlockY();
			record.z = loc.getBlockZ();
		}
		record.storage = encodeArray(grave.getStorage());
		record.armor = encodeArray(grave.getArmor());
		record.offhand = serializeItem(grave.getOffhand());
		record.extras = encodeArray(grave.getExtras().toArray(new ItemStack[0]));
		return record;
	}

	private static Grave fromRecord(GraveRecord record) {
		if (record == null || record.id == null || record.owner == null || record.world == null) {
			return null;
		}
		World world = Bukkit.getWorld(UUID.fromString(record.world));
		if (world == null) {
			return null;
		}
		Location block = new Location(world, record.x, record.y, record.z);
		Grave grave = new Grave(
				UUID.fromString(record.id),
				UUID.fromString(record.owner),
				record.characterOwner != null ? UUID.fromString(record.characterOwner) : null,
				parseUuid(record.killer),
				record.killerDisplay,
				record.protect,
				record.locked == null || record.locked,
				record.created,
				record.experience,
				decodeArray(record.storage, Grave.STORAGE_SLOTS),
				decodeArray(record.armor, Grave.ARMOR_SLOTS),
				deserializeItem(record.offhand),
				decodeList(record.extras),
				parseUuid(record.hologramUuid),
				block);
		grave.setKillerOnly(Boolean.TRUE.equals(record.killerOnly));
		grave.setPvePermakill(Boolean.TRUE.equals(record.pvePermakill));
		grave.setOwnerFactionId(record.ownerFactionId);
		grave.setOwnerGuildId(record.ownerGuildId);
		return grave;
	}

	private static UUID parseUuid(String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		try {
			return UUID.fromString(raw);
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	private static List<String> encodeArray(ItemStack[] items) throws IOException {
		List<String> encoded = new ArrayList<>();
		if (items == null) {
			return encoded;
		}
		for (ItemStack item : items) {
			encoded.add(serializeItem(item));
		}
		return encoded;
	}

	private static ItemStack[] decodeArray(List<String> encoded, int size) {
		ItemStack[] items = new ItemStack[size];
		if (encoded == null) {
			return items;
		}
		for (int i = 0; i < size && i < encoded.size(); i++) {
			items[i] = deserializeItem(encoded.get(i));
		}
		return items;
	}

	private static List<ItemStack> decodeList(List<String> encoded) {
		List<ItemStack> items = new ArrayList<>();
		if (encoded == null) {
			return items;
		}
		for (String raw : encoded) {
			ItemStack item = deserializeItem(raw);
			if (!Grave.isBlank(item)) {
				items.add(item);
			}
		}
		return items;
	}

	// Preserve the existing serialized item format so previously saved graves remain readable.
	@SuppressWarnings("deprecation")
	private static String serializeItem(ItemStack item) throws IOException {
		if (Grave.isBlank(item)) {
			return null;
		}
		try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
				BukkitObjectOutputStream out = new BukkitObjectOutputStream(bytes)) {
			out.writeObject(item);
			out.flush();
			return Base64.getEncoder().encodeToString(bytes.toByteArray());
		}
	}

	// Preserve the existing serialized item format so previously saved graves remain readable.
	@SuppressWarnings("deprecation")
	private static ItemStack deserializeItem(String data) {
		if (data == null || data.isEmpty()) {
			return null;
		}
		try (ByteArrayInputStream bytes = new ByteArrayInputStream(Base64.getDecoder().decode(data));
				BukkitObjectInputStream in = new BukkitObjectInputStream(bytes)) {
			Object value = in.readObject();
			return value instanceof ItemStack stack ? stack : null;
		} catch (Exception e) {
			return null;
		}
	}

	private static final class GraveRecord {
		String id;
		String owner;
		String characterOwner;
		String killer;
		String killerDisplay;
		boolean protect;
		Boolean locked;
		Boolean killerOnly;
		Boolean pvePermakill;
		String ownerFactionId;
		String ownerGuildId;
		long created;
		int experience;
		String hologramUuid;
		String world;
		int x;
		int y;
		int z;
		List<String> storage;
		List<String> armor;
		String offhand;
		List<String> extras;
	}
}
