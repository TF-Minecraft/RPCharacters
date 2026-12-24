package net.tfminecraft.rpcharacters.wardrobe;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.api.ProvinceSystemClient;
import net.tfminecraft.rpcharacters.identity.MaskService;
import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.utils.Texts;

/**
 * Pull wardrobe from PS, cache, apply on join/switch/mask.
 */
public final class WardrobeService {

	/** Soft refresh interval for online players with an active character (~45s). */
	private static final long SOFT_REFRESH_TICKS = 20L * 45L;

	private static BukkitTask softRefreshTask;

	private WardrobeService() {}

	public static void startSoftRefresh(org.bukkit.plugin.Plugin plugin) {
		stopSoftRefresh();
		softRefreshTask = Bukkit.getScheduler().runTaskTimer(
			plugin,
			WardrobeService::softRefreshOnlinePlayers,
			SOFT_REFRESH_TICKS,
			SOFT_REFRESH_TICKS
		);
	}

	public static void stopSoftRefresh() {
		if (softRefreshTask != null) {
			softRefreshTask.cancel();
			softRefreshTask = null;
		}
	}

	private static void softRefreshOnlinePlayers() {
		for (Player player : Bukkit.getOnlinePlayers()) {
			PlayerData pd = PlayerManager.get(player);
			if (pd == null || !pd.hasActiveCharacter()) {
				continue;
			}
			refreshActiveAsync(player);
		}
	}

	/** Refresh + apply for the player's current active character (if any). */
	public static void refreshActiveAsync(Player player) {
		refreshActiveAsync(player, null);
	}

	/**
	 * Refresh + apply. {@code onMainAfterSuccess} runs on the main thread after
	 * a successful pull and cache put (may be null).
	 */
	public static void refreshActiveAsync(Player player, Runnable onMainAfterSuccess) {
		if (player == null || !player.isOnline()) {
			return;
		}
		PlayerData pd = PlayerManager.get(player);
		if (pd == null || !pd.hasActiveCharacter()) {
			return;
		}
		RPCharacter active = pd.getActiveCharacter();
		refreshAsync(player, active.getId(), onMainAfterSuccess);
	}

	public static void refreshAsync(Player player, String characterId) {
		refreshAsync(player, characterId, null);
	}

	public static void refreshAsync(
		Player player,
		String characterId,
		Runnable onMainAfterSuccess
	) {
		if (player == null || !player.isOnline() || characterId == null || characterId.isBlank()) {
			return;
		}
		UUID playerId = player.getUniqueId();
		String uuid = playerId.toString();
		String cid = characterId.trim();
		var session = net.tfminecraft.tlibs.character.Characters.currentSession(player).orElse(null);
		Bukkit.getScheduler().runTaskAsynchronously(RPCharacters.plugin, () -> {
			ProvinceSystemClient.SimpleResult result =
				ProvinceSystemClient.fetchWardrobe(uuid, cid);
			if (!result.ok) {
				RPCharacters.plugin.getLogger().log(
					Level.WARNING,
					"Wardrobe pull failed for " + uuid + "/" + cid + ": " + result.error
				);
				return;
			}
			WardrobeSnapshot snapshot = WardrobeSnapshot.parse(result.body);
			if (snapshot == null || !cid.equalsIgnoreCase(snapshot.getCharacterId())) {
				RPCharacters.plugin.getLogger().warning(
					"Wardrobe pull returned unreadable JSON or a different character for " + uuid + "/" + cid
				);
				return;
			}
			List<String> pendingSlots = pendingSlotIds(snapshot);
			Bukkit.getScheduler().runTask(RPCharacters.plugin, () -> {
				Player online = Bukkit.getPlayer(playerId);
				if (online != player || !online.isOnline()
						|| session != null && !net.tfminecraft.tlibs.character.Characters.isCurrent(session)) {
					return;
				}
				PlayerData pd = PlayerManager.get(online);
				if (pd == null || !pd.hasActiveCharacter()) {
					return;
				}
				if (!cid.equalsIgnoreCase(pd.getActiveCharacter().getId())) {
					return;
				}
				WardrobeCache.captureAccountSkinIfNeeded(online);
				WardrobeCache.put(playerId, snapshot);
				net.tfminecraft.rpcharacters.mail.MailRecipientDirectory.cacheWardrobeSnapshot(
						playerId,
						snapshot);
				applyFor(online);
				MaskedSkinHint.tellOnce(online);
				if (!pendingSlots.isEmpty()) {
					ackPendingAsync(uuid, cid, pendingSlots);
				}
				if (onMainAfterSuccess != null) {
					onMainAfterSuccess.run();
				}
			});
		});
	}

	private static List<String> pendingSlotIds(WardrobeSnapshot snapshot) {
		List<String> out = new ArrayList<>();
		for (WardrobeSlotData slot : snapshot.getSlots().values()) {
			if (slot != null && slot.isApplyPending() && slot.canApply()) {
				out.add(slot.getSlot());
			}
		}
		return out;
	}

	private static void ackPendingAsync(
		String playerUuid,
		String characterId,
		List<String> slots
	) {
		Bukkit.getScheduler().runTaskAsynchronously(RPCharacters.plugin, () -> {
			ProvinceSystemClient.SimpleResult ack =
				ProvinceSystemClient.ackWardrobe(playerUuid, characterId, slots);
			if (!ack.ok) {
				RPCharacters.plugin.getLogger().log(
					Level.WARNING,
					"Wardrobe ack failed for " + playerUuid + "/" + characterId
						+ ": " + ack.error
				);
			}
		});
	}

	/**
	 * Apply current cache: masked if wearing mask, else active, else account skin.
	 */
	public static void applyFor(Player player) {
		if (player == null || !player.isOnline()) {
			return;
		}
		// Selection dresses everyone as Steve; late helmet or mask callbacks must not undo it.
		var bodies = RPCharacters.getCharacterBodies();
		if (bodies != null && bodies.isSelecting(player)) {
			return;
		}
		WardrobeCache.captureAccountSkinIfNeeded(player);
		WardrobeSnapshot snapshot = WardrobeCache.get(player);
		if (snapshot == null) {
			return;
		}
		PlayerData owner = PlayerManager.get(player);
		RPCharacter character = owner != null ? owner.getActiveCharacter() : null;
		if (character == null || !character.getId().equalsIgnoreCase(snapshot.getCharacterId())) {
			applyAccountSkin(player);
			return;
		}

		WardrobeSlotData worn = wornSlot(snapshot, MaskService.isMasked(player));
		if (worn != null) {
			SkinApplyHelper.apply(
				player,
				worn.getTextureValue(),
				worn.getTextureSignature()
			);
			return;
		}

		applyAccountSkin(player);
	}

	/**
	 * The skin a character shows: Masked while a mask is worn (when it has one), else the
	 * active skin; null means the account skin.
	 */
	static WardrobeSlotData wornSlot(WardrobeSnapshot snapshot, boolean masked) {
		if (snapshot == null) {
			return null;
		}
		if (masked) {
			WardrobeSlotData slot = snapshot.getSlot(WardrobeSnapshot.SLOT_MASKED);
			if (slot != null && slot.canApply()) {
				return slot;
			}
		}
		String active = snapshot.getActiveSlot();
		if (active != null && !active.isBlank()) {
			WardrobeSlotData slot = snapshot.getSlot(active);
			// A cache from before a rank drop may still name a slot that is now locked.
			if (slot != null && slot.isUnlocked() && slot.canApply()) {
				return slot;
			}
		}
		return null;
	}

	/**
	 * The skin to picture for a player out of character, such as in the player list.
	 * When {@code replaced} is false, show their current skin; otherwise show
	 * {@code textures}, or no skin at all when it is null.
	 */
	public record ListedSkin(boolean replaced, SkinTextures textures) {
		static final ListedSkin CURRENT = new ListedSkin(false, null);
	}

	/**
	 * The skin this player shows with any mask off. The player list names masked
	 * players, so showing the Masked skin there would reveal who is wearing a mask.
	 */
	public static ListedSkin listedSkin(Player player) {
		if (player == null || !MaskService.isMasked(player)) {
			return ListedSkin.CURRENT;
		}
		WardrobeSnapshot snapshot = WardrobeCache.get(player);
		PlayerData owner = PlayerManager.get(player);
		RPCharacter character = owner != null ? owner.getActiveCharacter() : null;
		if (snapshot == null || character == null
				|| !character.getId().equalsIgnoreCase(snapshot.getCharacterId())) {
			return ListedSkin.CURRENT;
		}
		return unmaskedSkin(snapshot, WardrobeCache.getAccountSkin(player));
	}

	/**
	 * For a masked player: their current skin when the mask has not changed it, else
	 * the skin they wear without it, or no skin when that one is not known.
	 */
	static ListedSkin unmaskedSkin(WardrobeSnapshot snapshot, SkinTextures account) {
		WardrobeSlotData worn = wornSlot(snapshot, true);
		if (worn == null || !WardrobeSnapshot.SLOT_MASKED.equals(worn.getSlot())) {
			return ListedSkin.CURRENT;
		}
		WardrobeSlotData plain = wornSlot(snapshot, false);
		if (plain != null) {
			return new ListedSkin(true, new SkinTextures(plain.getTextureValue(), plain.getTextureSignature()));
		}
		return new ListedSkin(true, account != null && account.isValid() ? account : null);
	}

	/** The worn skin when it is not Base and descriptions are on; null otherwise. */
	public static WardrobeSlotData wornDescribableSlot(Player owner) {
		if (owner == null) {
			return null;
		}
		WardrobeSnapshot snapshot = WardrobeCache.get(owner);
		if (snapshot == null || !snapshot.supportsDescriptions()) {
			return null;
		}
		PlayerData data = PlayerManager.get(owner);
		RPCharacter character = data != null ? data.getActiveCharacter() : null;
		if (character == null || !character.getId().equalsIgnoreCase(snapshot.getCharacterId())) {
			return null;
		}
		WardrobeSlotData worn = wornSlot(snapshot, MaskService.isMasked(owner));
		if (worn == null || WardrobeSnapshot.SLOT_BASE.equals(worn.getSlot())) {
			return null;
		}
		return worn;
	}

	/**
	 * What others read for this character right now when its worn skin has its own
	 * description; null to use the character description.
	 */
	public static String wornDescription(RPCharacter character) {
		if (character == null) {
			return null;
		}
		Player owner = character.getOwner();
		if (owner == null || !owner.isOnline()) {
			return null;
		}
		PlayerData data = PlayerManager.get(owner);
		if (data == null || data.getActiveCharacter() != character) {
			return null;
		}
		WardrobeSlotData worn = wornDescribableSlot(owner);
		return worn != null ? worn.getDescription() : null;
	}

	/**
	 * Save a skin's description on the website, then update the cached wardrobe without
	 * re-applying the skin. {@code description} null clears it.
	 */
	public static void setDescription(
		Player player,
		String slot,
		String description,
		ActiveCallback callback
	) {
		PlayerData pd = PlayerManager.get(player);
		if (player == null || !player.isOnline() || pd == null || !pd.hasActiveCharacter()) {
			callback.done(Texts.errorText("wardrobe.need-active-character"));
			return;
		}
		RPCharacter character = pd.getActiveCharacter();
		String characterId = character.getId();
		UUID playerId = player.getUniqueId();
		String uuid = playerId.toString();
		var session = net.tfminecraft.tlibs.character.Characters.currentSession(player).orElse(null);
		Bukkit.getScheduler().runTaskAsynchronously(RPCharacters.plugin, () -> {
			ProvinceSystemClient.SimpleResult result =
				ProvinceSystemClient.setWardrobeDescription(uuid, characterId, slot, description);
			WardrobeSnapshot updated = result.ok ? WardrobeSnapshot.parse(result.body) : null;
			Bukkit.getScheduler().runTask(RPCharacters.plugin, () -> {
				Player online = Bukkit.getPlayer(playerId);
				if (online != player || !online.isOnline()) {
					return;
				}
				PlayerData current = PlayerManager.get(online);
				if (current == null || current.getActiveCharacter() != character
						|| session != null && !net.tfminecraft.tlibs.character.Characters.isCurrent(session)) {
					callback.done(Texts.errorText("wardrobe.character-changed"));
					return;
				}
				if (!result.ok) {
					RPCharacters.plugin.getLogger().warning(
						"Wardrobe description save failed for " + uuid + "/" + characterId + ": " + result.error);
					callback.done(Texts.errorText("wardrobe.description-not-saved"));
					return;
				}
				// Change only this skin's text, so a pull or equip still in flight keeps the rest.
				WardrobeSnapshot cached = WardrobeCache.get(playerId);
				WardrobeSlotData saved = updated != null && characterId.equalsIgnoreCase(updated.getCharacterId())
					? updated.getSlot(slot) : null;
				if (saved != null && cached != null && characterId.equalsIgnoreCase(cached.getCharacterId())) {
					WardrobeCache.put(playerId, cached.withDescription(slot, saved.getDescription()));
				} else {
					refreshActiveAsync(online);
				}
				callback.done(null);
			});
		});
	}

	private static void applyAccountSkin(Player player) {
		SkinTextures account = WardrobeCache.getAccountSkin(player);
		if (account != null && account.isValid()) {
			SkinApplyHelper.apply(player, account);
		}
	}

	/**
	 * Set active swappable slot (local + PS), then apply.
	 * @return null on success, else error message for the player
	 */
	public static void setActiveAndApply(
		Player player,
		String slot,
		ActiveCallback callback
	) {
		if (player == null || !player.isOnline()) {
			if (callback != null) {
				callback.done(Texts.errorText("wardrobe.offline"));
			}
			return;
		}
		String slotKey = normalizeSwappable(slot);
		if (slotKey == null) {
			if (callback != null) {
				callback.done(Texts.errorText("wardrobe.unknown-slot", "extra", WardrobeSlots.MAX_SWAPPABLE - 1,
					"max", WardrobeSlots.MAX_SWAPPABLE));
			}
			return;
		}
		WardrobeSnapshot snapshot = WardrobeCache.get(player);
		if (snapshot == null) {
			if (callback != null) {
				callback.done(Texts.errorText("wardrobe.still-loading"));
			}
			return;
		}
		WardrobeSlotData data = snapshot.getSlot(slotKey);
		if (data == null || !data.isUnlocked() || !data.isFilled() || !data.canApply()) {
			if (callback != null) {
				callback.done(Texts.errorText("wardrobe.slot-empty-or-locked"));
			}
			return;
		}

		PlayerData pd = PlayerManager.get(player);
		if (pd == null || !pd.hasActiveCharacter()) {
			if (callback != null) {
				callback.done(Texts.errorText("wardrobe.need-active-character"));
			}
			return;
		}
		RPCharacter character = pd.getActiveCharacter();
		String characterId = character.getId();
		if (!characterId.equalsIgnoreCase(snapshot.getCharacterId())) {
			if (callback != null) {
				callback.done(Texts.errorText("wardrobe.still-loading"));
			}
			return;
		}
		UUID playerId = player.getUniqueId();
		String uuid = playerId.toString();
		var session = net.tfminecraft.tlibs.character.Characters.currentSession(player).orElse(null);

		Bukkit.getScheduler().runTaskAsynchronously(RPCharacters.plugin, () -> {
			ProvinceSystemClient.SimpleResult result =
				ProvinceSystemClient.setWardrobeActive(uuid, characterId, slotKey);
			Bukkit.getScheduler().runTask(RPCharacters.plugin, () -> {
				Player online = Bukkit.getPlayer(playerId);
				if (online != player || !online.isOnline()) {
					if (callback != null) {
						callback.done(Texts.errorText("wardrobe.went-offline"));
					}
					return;
				}
				PlayerData current = PlayerManager.get(online);
				if (current == null || current.getActiveCharacter() != character
						|| session != null && !net.tfminecraft.tlibs.character.Characters.isCurrent(session)) {
					if (callback != null) {
						callback.done(Texts.errorText("wardrobe.character-changed-reopen"));
					}
					return;
				}
				if (!result.ok) {
					if (callback != null) {
						callback.done(
							Texts.errorText("wardrobe.not-set", "reason",
								result.error != null ? result.error : Texts.plain("wardrobe.not-set-reason"))
						);
					}
					return;
				}
				WardrobeSnapshot cached = WardrobeCache.get(playerId);
				if (cached != null
					&& characterId.equalsIgnoreCase(cached.getCharacterId())) {
					cached.setActiveSlot(slotKey);
				}
				WardrobeGui.closeIfOpen(online);
				applyFor(online);
				if (callback != null) {
					callback.done(null);
				}
			});
		});
	}

	public static String labelForSlot(WardrobeSnapshot snapshot, String slot) {
		if (snapshot != null && slot != null) {
			WardrobeSlotData data = snapshot.getSlot(slot);
			if (data != null) {
				String custom = data.getDisplayName();
				if (custom != null && !custom.isBlank()) {
					return custom.trim();
				}
			}
		}
		return labelForSlot(slot);
	}

	public static String labelForSlot(String slot) {
		return WardrobeSlots.label(slot);
	}

	public static String normalizeSwappable(String raw) {
		return WardrobeSlots.normalize(raw);
	}

	@FunctionalInterface
	public interface ActiveCallback {
		/** {@code error} null means success. */
		void done(String error);
	}
}
