package net.tfminecraft.rpcharacters.managers;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;

import net.tfminecraft.tlibs.shaded.lang3.text.WordUtils;
import net.Indyuce.mmocore.MMOCore;
import net.Indyuce.mmocore.api.player.profess.PlayerClass;
import net.tfminecraft.rpcharacters.Cache;
import net.tfminecraft.rpcharacters.classpick.ClassPickService;
import net.tfminecraft.rpcharacters.Permissions;
import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.creation.CharacterCreation;
import net.tfminecraft.rpcharacters.creation.Dependency;
import net.tfminecraft.rpcharacters.creation.Stage;
import net.tfminecraft.rpcharacters.creation.StageEditLock;
import net.tfminecraft.rpcharacters.paidchange.PaidChangeService;
import net.tfminecraft.rpcharacters.creation.stages.AttributesStage;
import net.tfminecraft.rpcharacters.creation.stages.SelectionStage;
import net.tfminecraft.rpcharacters.creation.stages.SummaryStage;
import net.tfminecraft.rpcharacters.enums.ConfirmType;
import net.tfminecraft.rpcharacters.holder.RPCHolder;
import net.tfminecraft.rpcharacters.loaders.RaceLoader;
import net.tfminecraft.rpcharacters.loaders.StageLoader;
import net.tfminecraft.rpcharacters.loaders.TraitLoader;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.objects.SelectableItem;
import net.tfminecraft.rpcharacters.objects.attributes.AttributeData;
import net.tfminecraft.rpcharacters.objects.attributes.AttributeModifier;
import net.tfminecraft.rpcharacters.objects.experience.ExperienceModifier;
import net.tfminecraft.rpcharacters.objects.races.Race;
import net.tfminecraft.rpcharacters.objects.trait.PotionData;
import net.tfminecraft.rpcharacters.objects.trait.Trait;
import net.tfminecraft.rpcharacters.objects.trait.TraitEffectResolver;
import net.tfminecraft.rpcharacters.utils.AgeFormatter;
import net.tfminecraft.rpcharacters.utils.ClueFormatter;
import net.tfminecraft.rpcharacters.utils.ClueProgressFormatter;
import net.tfminecraft.rpcharacters.utils.RPTexts;
import net.tfminecraft.rpcharacters.utils.Texts;
import net.tfminecraft.rpcharacters.utils.TraitStateFormat;
import net.tfminecraft.rpcharacters.identity.DisplayIdentityService;
import net.tfminecraft.rpcharacters.identity.PersonaService;
import net.tfminecraft.rpcharacters.mmocore.MmoCoreAttributeHelper;
import net.tfminecraft.rpcharacters.mmocore.MmoCoreClassGuiHelper;
import net.tfminecraft.rpcharacters.persona.CharacterSlotService;
import net.tfminecraft.rpcharacters.persona.PermissionGroupService;
import net.tfminecraft.rpcharacters.enums.CreationGuiContext;
import net.tfminecraft.rpcharacters.enums.Status;
import net.tfminecraft.rpcharacters.permadeath.PermadeathService;

public class InventoryManager {
	private static final String CHARACTER_ID_KEY = "character_id";
	private static final String CLUE_INDEX_KEY = "clue_index";
	private static final String OPEN_CLUES_GUI_KEY = "open_clues_gui";
	private static final String SUMMARY_ACTION_KEY = "summary_action";
	public static final String OPEN_CLASS_PICK_KEY = "open_class_pick";
	public static final int CLASS_PICK_SLOT = 22;
	public static final int WILL_SLOT = 2;

	private static String t(String raw) {
		return RPTexts.formatGui(raw);
	}

	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public void characterView(Player p, RPCharacter c) {
		PlayerData pd = PlayerManager.get(c.getOwner());
		Inventory i = RPCharacters.plugin.getServer().createInventory(new RPCHolder(c.getOwner(), RPCHolder.Menu.CHARACTER_INFO), 27, Texts.menuTitle("menu.character-info"));
		i.setItem(10, getCharacterItem(c, false));
		i.setItem(12, getDescriptionItem(c));
		i.setItem(14, getTraitsItem(c, p));
		if (c.getStatus().equals(Status.ALIVE) && c.getOwner().equals(p)) {
			i.setItem(16, getCluesPreviewItem(c));
		}
		i.setItem(26, getBackButton());
		if(c.getStatus().equals(Status.ALIVE) && c.getOwner().equals(p)) {
			i.setItem(8, getKillItem());
		}
		if (c.getStatus().equals(Status.DEAD) && Permissions.isAdmin(p)) {
			boolean canRevive = CharacterSlotService.hasFreeSlot(c.getOwner(), pd);
			int alive = pd.getCharacters(Status.ALIVE).size();
			int max = CharacterSlotService.getMaxAliveCharacters(c.getOwner());
			i.setItem(4, getReviveItem(canRevive, alive, max));
		}
		if(c.getStatus().equals(Status.ALIVE) && !c.isActive() && (!PermissionGroupService.hasCharacterSwitchCooldown(p, pd) || Permissions.isAdmin(p)) && c.getOwner().equals(p)) {
			i.setItem(6, getSwitchItem());
		}
		if (c.getStatus().equals(Status.ALIVE) && c.isActive() && c.getOwner().equals(p)) {
			i.setItem(WILL_SLOT, getWillItem(c));
		}
		if (c.getStatus().equals(Status.ALIVE) && c.isActive() && c.getOwner().equals(p) && ClassPickService.isEnabled()) {
			i.setItem(CLASS_PICK_SLOT, getClassPickItem(c));
		}
		int slotn = 0;
		while(slotn < i.getSize()) {
			if(i.getItem(slotn) == null) {
				ItemStack fill = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
				ItemMeta fm = fill.getItemMeta();
				fm.setDisplayName(t(RPTexts.MUTED + " "));
				fill.setItemMeta(fm);
				i.setItem(slotn, fill);
			}
			slotn++;
		}
		p.openInventory(i);
	}

	public void cluesView(Player viewer, RPCharacter c) {
		cluesView(viewer, c, CreationGuiContext.NONE, null);
	}

	@SuppressWarnings("deprecation")
	public void cluesView(Player viewer, RPCharacter c, CreationGuiContext context, CharacterCreation creation) {
		int clueCount = c.getPlayerClues().size();
		int rows = Math.max(3, Math.min(6, ((clueCount + 1 + 8) / 9) + 1));
		String title = ClueProgressFormatter.guiTitle(c);
		RPCHolder holder = context == CreationGuiContext.CREATION_SUMMARY
				|| context == CreationGuiContext.EDIT_SUMMARY
				? new RPCHolder(c.getOwner(), RPCHolder.Menu.CLUES, creation, context)
				: new RPCHolder(c.getOwner(), RPCHolder.Menu.CLUES);
		Inventory i = RPCharacters.plugin.getServer().createInventory(holder, rows * 9, title);

		NamespacedKey characterKey = new NamespacedKey(RPCharacters.plugin, CHARACTER_ID_KEY);
		NamespacedKey clueIndexKey = new NamespacedKey(RPCharacters.plugin, CLUE_INDEX_KEY);

		int slot = 0;
		List<String> clues = c.getPlayerClues();
		for (int index = 0; index < clues.size(); index++) {
			if (slot == 8) slot++; // PlayerManager reserves this slot for Add Clue.
			if (slot >= i.getSize() - 9) break;
			ItemStack paper = new ItemStack(Material.PAPER, 1);
			ItemMeta meta = paper.getItemMeta();
			meta.setDisplayName(Texts.line("menu.clue", "number", (index + 1)));
			List<String> lore = new ArrayList<>();
			lore.add(clues.get(index));
			lore.add(RPTexts.spacer());
			lore.add(Texts.line("menu.click-remove"));
			meta.setLore(lore);
			meta.getPersistentDataContainer().set(characterKey, PersistentDataType.STRING, c.getId());
			meta.getPersistentDataContainer().set(clueIndexKey, PersistentDataType.INTEGER, index);
			paper.setItemMeta(meta);
			i.setItem(slot, paper);
			slot++;
		}

		if (c.canAddClue() && c.getOwner().equals(viewer)) {
			ItemStack add = new ItemStack(Material.LIME_DYE, 1);
			ItemMeta addMeta = add.getItemMeta();
			addMeta.setDisplayName(Texts.line("menu.add-clue"));
			List<String> addLore = new ArrayList<>();
			addLore.add(Texts.line("menu.click-type-new-clue"));
			if (c.hasEnoughClues()) {
				addLore.add(Texts.line("menu.clue-minimum-met", "max", Cache.maxClues));
			}
			addMeta.setLore(addLore);
			addMeta.getPersistentDataContainer().set(characterKey, PersistentDataType.STRING, c.getId());
			add.setItemMeta(addMeta);
			i.setItem(8, add);
		} else if (!c.canAddClue() && c.getOwner().equals(viewer)) {
			ItemStack max = new ItemStack(Material.GRAY_DYE, 1);
			ItemMeta maxMeta = max.getItemMeta();
			maxMeta.setDisplayName(Texts.line("menu.clue-limit-reached"));
			List<String> maxLore = new ArrayList<>();
			maxLore.add(Texts.line("menu.cannot-more-than-clues", "max", Cache.maxClues));
			maxMeta.setLore(maxLore);
			max.setItemMeta(maxMeta);
			i.setItem(8, max);
		}

		i.setItem(i.getSize() - 1, getBackButton(c.getId()));

		int slotn = 0;
		while (slotn < i.getSize()) {
			if (i.getItem(slotn) == null) {
				ItemStack fill = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
				ItemMeta fm = fill.getItemMeta();
				fm.setDisplayName(t(RPTexts.MUTED + " "));
				fill.setItemMeta(fm);
				i.setItem(slotn, fill);
			}
			slotn++;
		}
		viewer.openInventory(i);
	}

	@SuppressWarnings("deprecation")
	public void creationSummaryView(Player player, CharacterCreation creation, SummaryStage summary) {
		boolean editing = creation.isEditing();
		String title = Texts.menuTitle(editing ? "menu.edit-character" : "menu.creation-summary");
		Inventory inventory = RPCharacters.plugin.getServer().createInventory(
				new RPCHolder(player, RPCHolder.Menu.CREATION_SUMMARY, summary, creation),
				54,
				title);
		RPCharacter character = creation.getCharacter();
		NamespacedKey actionKey = new NamespacedKey(RPCharacters.plugin, SUMMARY_ACTION_KEY);

		int[] entrySlots = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25,
				28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};
		int slotIndex = 0;

		for (var entry : summary.getEntries().entrySet()) {
			if (slotIndex >= entrySlots.length) {
				break;
			}
			String entryKey = entry.getKey();
			String stageId = entry.getValue();
			ItemStack item = buildSummaryEntryItem(player, character, entryKey, stageId, editing);
			if (item == null) {
				continue;
			}
			ItemMeta meta = item.getItemMeta();
			if (meta != null) {
				boolean locked = editing && isSummaryEntryLocked(player, character, stageId);
				if (!locked || PaidChangeService.canPayToOpen(StageLoader.getById(stageId))) {
					String action = "clues".equalsIgnoreCase(stageId) ? "clues" : "edit:" + stageId;
					meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, action);
				}
				item.setItemMeta(meta);
			}
			inventory.setItem(entrySlots[slotIndex++], item);
		}

		boolean canConfirm = editing || canConfirmCreation(creation);
		ItemStack confirm = new ItemStack(canConfirm ? Material.LIME_CONCRETE : Material.RED_CONCRETE, 1);
		ItemMeta confirmMeta = confirm.getItemMeta();
		if (confirmMeta != null) {
			if (editing) {
				confirmMeta.setDisplayName(Texts.line("menu.done"));
				confirmMeta.setLore(List.of(Texts.line("menu.close-editor")));
			} else {
				confirmMeta.setDisplayName(Texts.line(canConfirm ? "menu.confirm-character" : "menu.cannot-confirm-yet"));
				List<String> confirmLore = new ArrayList<>();
				if (!canConfirm) {
					confirmLore.add(Texts.line("menu.complete-all-required-choices"));
				} else {
					confirmLore.add(Texts.line("menu.click-create-character"));
				}
				confirmMeta.setLore(confirmLore);
			}
			confirmMeta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, "confirm");
			confirm.setItemMeta(confirmMeta);
		}
		inventory.setItem(53, confirm);

		ItemStack cancel = createCancelItem(creation);
		ItemMeta cancelMeta = cancel.getItemMeta();
		if (cancelMeta != null) {
			cancelMeta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, "cancel");
			cancel.setItemMeta(cancelMeta);
		}
		inventory.setItem(45, cancel);

		fillEmptySlots(inventory);
		player.openInventory(inventory);
	}

	private boolean isSummaryEntryLocked(Player player, RPCharacter character, String stageId) {
		if ("clues".equalsIgnoreCase(stageId)) {
			return false;
		}
		Stage stage = StageLoader.getById(stageId);
		if (CreationManager.isClassStage(stage) && ClassPickService.isEnabled()) {
			return false;
		}
		return stage != null && !StageEditLock.canEdit(player, stage, character);
	}

	private boolean canConfirmCreation(CharacterCreation creation) {
		RPCharacter character = creation.getCharacter();
		if (character == null) {
			return false;
		}
		PlayerData pd = PlayerManager.get(creation.getCharacter().getOwner());
		if (pd == null || !CharacterSlotService.hasFreeSlot(character.getOwner(), pd)) {
			return false;
		}
		if (!character.hasEnoughClues()) {
			return false;
		}
		if (character.getName() == null || character.getName().isBlank()) {
			return false;
		}
		if (!character.hasMMOClass()) {
			return false;
		}
		if (character.getRace() == null) {
			return false;
		}
		if (character.getBirthday() == null || character.getBirthday().isBlank()) {
			return false;
		}
		String description = character.getPersonaDescription();
		return description != null && !description.isBlank();
	}

	@SuppressWarnings("deprecation")
	private ItemStack buildSummaryEntryItem(Player player, RPCharacter character, String entryKey, String stageId,
			boolean editing) {
		String label = WordUtils.capitalize(entryKey.replace('_', ' '));
		String clickToChange = summaryValue(Texts.line("menu.click-change"));
		List<String> lore = new ArrayList<>();
		boolean locked = editing && isSummaryEntryLocked(player, character, stageId);
		Stage editedStage = editing && !"clues".equalsIgnoreCase(stageId) ? StageLoader.getById(stageId) : null;
		List<String> paidLore = CreationManager.isClassStage(editedStage) && ClassPickService.isEnabled()
				? ClassPickService.pricingLore(character, Texts.line("menu.click-open-class-picker"))
				: StageEditLock.isSealed(editedStage, character) ? null
				: PaidChangeService.summaryLore(editedStage, character, locked);
		if (paidLore != null) {
			for (String line : paidLore) {
				lore.add(summaryValue(line));
			}
		} else {
			if (locked) {
				lore.add(summaryValue(Texts.errorText("menu.locked")));
			} else {
				lore.add(clickToChange);
			}
			String lockLore = StageEditLock.lockLore(editedStage, character);
			if (lockLore != null && !locked) {
				lore.add(summaryValue(lockLore));
			}
		}
		ItemStack item;

		switch (entryKey.toLowerCase(Locale.ROOT)) {
			case "name" -> {
				item = new ItemStack(Material.NAME_TAG, 1);
				if (character.getName() != null && !character.getName().isBlank()) {
					lore.add(0, summaryValue(RPTexts.WHITE + character.getName()));
				} else {
					lore.add(0, summaryValue(Texts.line("menu.not-set")));
				}
			}
			case "class" -> {
				item = new ItemStack(Material.NETHERITE_SWORD, 1);
				if (character.hasMMOClass()) {
					PlayerClass playerClass = MMOCore.plugin.classManager.get(character.getMMOClass());
					if (playerClass != null && playerClass.getIcon() != null
							&& playerClass.getIcon().getType() != Material.AIR) {
						item = playerClass.getIcon().clone();
					}
					String className = playerClass != null
						? playerClass.getName()
						: character.getMMOClass();
					lore.add(0, summaryValue(RPTexts.WHITE + className));
				} else {
					lore.add(0, summaryValue(Texts.line("menu.not-selected")));
				}
			}
			case "race" -> {
				item = new ItemStack(Material.PLAYER_HEAD, 1);
				if (character.getRace() != null) {
					lore.add(0, summaryValue(RPTexts.WHITE + character.getRace().getName()));
				} else {
					lore.add(0, summaryValue(Texts.line("menu.not-selected")));
				}
			}
			case "age" -> {
				item = new ItemStack(Material.CLOCK, 1);
				lore.add(0, summaryValue(Texts.line("menu.age", "age", PersonaService.resolveAge(character))));
				lore.add(1, summaryValue(Texts.line("menu.birthday", "birthday", PersonaService.resolveBirthday(character))));
			}
			case "description" -> {
				item = new ItemStack(Material.WRITABLE_BOOK, 1);
				String description = character.getPersonaDescription();
				if (description == null || description.isBlank()) {
					lore.add(0, summaryValue(Texts.line("menu.not-set")));
				} else {
					lore.addAll(0, wrapSummaryText(description, 40));
				}
			}
			case "clues" -> {
				item = new ItemStack(Material.BOOK, 1);
				lore.add(0, summaryValue(RPTexts.WHITE
					+ character.getPlayerClues().size() + "/" + character.getCluesNeeded()));
				lore.add(1, summaryValue(Texts.line("menu.rpcharacter-clues")));
				lore.removeAll(List.of(clickToChange, summaryValue(Texts.line("paid-change.click-change"))));
			}
			case "attributes" -> {
				item = new ItemStack(Material.PAPER, 1);
				List<String> attrLines = buildAttributeSummaryLines(character);
				if (attrLines.isEmpty()) {
					lore.add(0, summaryValue(Texts.line("menu.not-selected")));
				} else {
					lore.addAll(0, attrLines);
				}
			}
			default -> {
				if ("clues".equalsIgnoreCase(stageId)) {
					return null;
				}
				List<String> traitNames = new ArrayList<>();
				if (character.getTraits() != null) {
					for (Trait trait : character.getTraits()) {
						if (trait.getTraitData().getKey().equalsIgnoreCase(entryKey)) {
							traitNames.add(TraitEffectResolver.resolveDisplayName(character, trait));
						}
					}
				}
				item = new ItemStack(Material.PAPER, 1);
				if (traitNames.isEmpty()) {
					lore.add(0, summaryValue(Texts.line("menu.not-selected")));
				} else {
					int insertAt = 0;
					for (String traitName : traitNames) {
						lore.add(insertAt++, summaryValue(traitName));
					}
				}
			}
		}

		ItemMeta meta = item.getItemMeta();
		if (meta != null) {
			meta.setDisplayName(summaryValue(Texts.code("warning") + label));
			meta.setLore(lore);
			item.setItemMeta(meta);
		}
		return item;
	}

	private String summaryValue(String colouredBody) {
		return t(RPTexts.RESET + colouredBody);
	}

	private List<String> buildAttributeSummaryLines(RPCharacter character) {
		List<String> lines = new ArrayList<>();
		List<String> attrs = Cache.attributes;
		if (attrs == null || attrs.isEmpty()) {
			return lines;
		}
		for (String attr : attrs) {
			if (attr == null || attr.isBlank()) {
				continue;
			}
			int rank = 0;
			int maxCheck = 16;
			for (Stage stage : StageLoader.oList) {
				if (stage instanceof AttributesStage attributes) {
					maxCheck = Math.max(1, attributes.getMaxRank());
					break;
				}
			}
			for (int n = 1; n <= maxCheck; n++) {
				if (hasTraitId(character, AttributesStage.traitId(attr, n))) {
					rank = n;
				} else {
					break;
				}
			}
			if (rank > 0) {
				lines.add(summaryValue(RPTexts.WHITE
					+ MmoCoreAttributeHelper.displayName(attr) + " +" + rank));
			}
		}
		return lines;
	}

	private static boolean hasTraitId(RPCharacter character, String id) {
		if (character == null || character.getTraits() == null || id == null) {
			return false;
		}
		for (Trait trait : character.getTraits()) {
			if (trait.getId().equalsIgnoreCase(id)) {
				return true;
			}
		}
		return false;
	}

	private List<String> wrapSummaryText(String text, int width) {
		List<String> lines = new ArrayList<>();
		String[] words = text.split("\\s+");
		StringBuilder current = new StringBuilder();
		for (String word : words) {
			if (current.length() + word.length() + 1 > width) {
				lines.add(summaryValue(RPTexts.MUTED + current));
				current = new StringBuilder(word);
			} else if (current.length() == 0) {
				current.append(word);
			} else {
				current.append(' ').append(word);
			}
		}
		if (current.length() > 0) {
			lines.add(summaryValue(RPTexts.MUTED + current));
		}
		return lines;
	}

	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	private void fillEmptySlots(Inventory inventory) {
		for (int slot = 0; slot < inventory.getSize(); slot++) {
			if (inventory.getItem(slot) == null) {
				ItemStack fill = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
				ItemMeta meta = fill.getItemMeta();
				meta.setDisplayName(t(RPTexts.MUTED + " "));
				fill.setItemMeta(meta);
				inventory.setItem(slot, fill);
			}
		}
	}

	@SuppressWarnings("deprecation")
	public ItemStack getCluesPreviewItem(RPCharacter c) {
		ItemStack i = new ItemStack(Material.BOOK, 1);
		ItemMeta meta = i.getItemMeta();
		meta.setDisplayName(Texts.line("menu.character-clues"));
		List<String> lore = new ArrayList<>();
		lore.add(t(RPTexts.MUTED + "------------------------"));
		lore.add(Texts.line("menu.clues", "count", c.getPlayerClues().size(), "needed", c.getCluesNeeded()));
		lore.add(RPTexts.spacer());
		if (c.getPlayerClues().isEmpty()) {
			lore.add(Texts.line("menu.no-clues-yet"));
		} else {
			for (String clue : c.getPlayerClues()) {
				lore.add(clue);
			}
		}
		lore.add(RPTexts.spacer());
		lore.add(t(RPTexts.MUTED + "------------------------"));
		lore.add(Texts.line("menu.rpcharacter-clues"));
		meta.setLore(lore);
		NamespacedKey characterKey = new NamespacedKey(RPCharacters.plugin, CHARACTER_ID_KEY);
		NamespacedKey openKey = new NamespacedKey(RPCharacters.plugin, OPEN_CLUES_GUI_KEY);
		meta.getPersistentDataContainer().set(characterKey, PersistentDataType.STRING, c.getId());
		meta.getPersistentDataContainer().set(openKey, PersistentDataType.BYTE, (byte) 1);
		i.setItemMeta(meta);
		return i;
	}

	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public void traitsView(Player p, RPCharacter c) {
		int visibleTraitCount = 0;
		for(Trait t : c.getTraits()) {
			if(Cache.backgroundTraitTypes.contains(t.getTraitData().getKey()) || !shownTo(p, c, t)) continue;
			visibleTraitCount++;
		}
		int rows = Math.max(3, Math.min(6, ((visibleTraitCount + 1) + 8) / 9));
		Inventory i = RPCharacters.plugin.getServer().createInventory(new RPCHolder(c.getOwner(), RPCHolder.Menu.TRAITS), rows * 9, Texts.menuTitle("menu.trait-list"));

		int slot = 0;
		for(Trait t : c.getTraits()) {
			if(slot >= i.getSize() - 1) break;
			if(Cache.backgroundTraitTypes.contains(t.getTraitData().getKey()) || !shownTo(p, c, t)) continue;
			i.setItem(slot, getTraitInfoItem(t, c));
			slot++;
		}
		i.setItem(i.getSize() - 1, getBackButton(c.getId()));

		int slotn = 0;
		while(slotn < i.getSize()) {
			if(i.getItem(slotn) == null) {
				ItemStack fill = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
				ItemMeta fm = fill.getItemMeta();
				fm.setDisplayName(t(RPTexts.MUTED + " "));
				fill.setItemMeta(fm);
				i.setItem(slotn, fill);
			}
			slotn++;
		}
		p.openInventory(i);
	}
	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public void deadView(Player p, Player t) {
		Inventory i = RPCharacters.plugin.getServer().createInventory(new RPCHolder(t, RPCHolder.Menu.DEAD_CHARACTERS), 27, Texts.menuTitle("menu.dead-characters"));
		PlayerData pd = PlayerManager.get(t);
		for(int x = 0; x<i.getSize()-1; x++) {
			List<RPCharacter> chars = pd.getCharacters(Status.DEAD);
			if(x < chars.size()) {
				i.setItem(x, getCharacterItem(chars.get(x), true));
			}
		}
		i.setItem(i.getSize()-1, getBackButton());
		int slotn = 0;
		while(slotn < i.getSize()) {
			if(i.getItem(slotn) == null) {
				ItemStack fill = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
				ItemMeta fm = fill.getItemMeta();
				fm.setDisplayName(t(RPTexts.MUTED + " "));
				fill.setItemMeta(fm);
				i.setItem(slotn, fill);
			}
			slotn++;
		}
		p.openInventory(i);
	}
	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public void profileView(Player p, Player t) {
		Inventory i = RPCharacters.plugin.getServer().createInventory(new RPCHolder(t, RPCHolder.Menu.CHARACTERS), 27, Texts.menuTitle("menu.character-menu"));
		i.setItem(0, getPlayerHead(t));
		PlayerData pd = PlayerManager.get(t);
		List<RPCharacter> aliveChars = pd.getCharacters(Status.ALIVE);
		int maxAllowed = CharacterSlotService.getMaxAliveCharacters(t);
		boolean overLimit = aliveChars.size() > maxAllowed;
		for (int slotIndex = 0; slotIndex < CharacterSlotService.getDisplaySlotCount(); slotIndex++) {
			int inventorySlot = Cache.characterSlots.get(slotIndex);
			if (slotIndex < aliveChars.size()) {
				i.setItem(inventorySlot, getCharacterItem(aliveChars.get(slotIndex), true, overLimit));
			} else if (slotIndex < maxAllowed) {
				i.setItem(inventorySlot, getEmptyCharacterItem(pd));
			} else if (CharacterSlotService.shouldShowLockedSlot(slotIndex, maxAllowed)) {
				i.setItem(inventorySlot, getLockedCharacterItem(t, slotIndex));
			}
		}
		i.setItem(Cache.deadSlot, getDeadCharactersItem(pd));
		int slotn = 0;
		while(slotn < i.getSize()) {
			if(i.getItem(slotn) == null) {
				ItemStack fill = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
				ItemMeta fm = fill.getItemMeta();
				fm.setDisplayName(t(RPTexts.MUTED + " "));
				fill.setItemMeta(fm);
				i.setItem(slotn, fill);
			}
			slotn++;
		}
		p.openInventory(i);
	}
	public void selectionView(Player player, SelectionStage s, CharacterCreation cc) {
		String label = s.getKey();
		if (label == null || label.isBlank()) {
			label = s.getTarget() != null ? s.getTarget() : Texts.plain("menu.unnamed-stage");
		}
		@SuppressWarnings("deprecation")
		Inventory i = RPCharacters.plugin.getServer().createInventory(new RPCHolder(player, s), s.getSize(), Texts.menuTitle("menu.selection", "label", WordUtils.capitalize(label)));
		for(int x = 0; x<s.getSlots().size(); x++) {
			if(x >= s.getOptions().size()) break;
			i.setItem(s.getSlots().get(x), getSelectableItem(player, s, s.getOptions().get(x), cc));
		}
		i.setItem(s.getSize()-1, getConfirmItem());
		if(cc != null) i.setItem(s.getSize()-9, createCancelItem(cc));
		player.openInventory(i);
	}
	public void selectionUpdate(Inventory i, Player player, SelectionStage s, CharacterCreation cc) {
		for(int x = 0; x<s.getSlots().size(); x++) {
			if(x >= s.getOptions().size()) break;
			i.setItem(s.getSlots().get(x), getSelectableItem(player, s, s.getOptions().get(x), cc));
		}
	}

	/**
	 * Vertical sheet slots for an attribute: [up, center, down] = center ± 9.
	 * Prefer {@link AttributesStage#getSheetSlots(String)}.
	 */
	public static int[] attributeSheetSlots(AttributesStage s, String attr) {
		if (s == null) {
			return new int[] {-1, -1, -1};
		}
		return s.getSheetSlots(attr);
	}

	/** @deprecated Use {@link #attributeSheetSlots(AttributesStage, String)}. */
	@Deprecated
	public static int[] attributeSheetSlots(int attrIndex) {
		int[] centers = {20, 21, 22, 23, 24, 25};
		if (attrIndex < 0 || attrIndex >= centers.length) {
			return new int[] {-1, -1, -1};
		}
		int center = centers[attrIndex];
		return new int[] {center - 9, center, center + 9};
	}

	public void attributesView(Player player, AttributesStage s, CharacterCreation cc) {
		@SuppressWarnings("deprecation")
		Inventory i = RPCharacters.plugin.getServer().createInventory(
			new RPCHolder(player, s),
			s.getSize(),
			Texts.menuTitle("menu.attributes")
		);
		attributesUpdate(i, player, s, cc);
		player.openInventory(i);
	}

	public void attributesUpdate(Inventory i, Player player, AttributesStage s, CharacterCreation cc) {
		for (int slot = 0; slot < s.getSize(); slot++) {
			i.setItem(slot, null);
		}
		i.setItem(4, getAttributePointsHeader(s));
		for (String attr : s.getAttributes()) {
			int[] slots = s.getSheetSlots(attr);
			if (slots[0] >= 0) {
				i.setItem(slots[0], getAttributePlusItem(attr, s));
			}
			if (slots[1] >= 0) {
				i.setItem(slots[1], getAttributeStatItem(attr, s));
			}
			if (slots[2] >= 0) {
				i.setItem(slots[2], getAttributeMinusItem(attr, s));
			}
		}
		if (cc != null) {
			i.setItem(s.getSize() - 9, createCancelItem(cc));
		} else {
			i.setItem(s.getSize() - 9, createCancelItem(null));
		}
		i.setItem(s.getSize() - 1, getAttributeConfirmItem(s));
	}

	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public ItemStack getAttributePointsHeader(AttributesStage s) {
		ItemStack i = new ItemStack(Material.EXPERIENCE_BOTTLE, Math.max(1, Math.min(64, s.getRemaining())));
		ItemMeta meta = i.getItemMeta();
		meta.setDisplayName(Texts.line("menu.points-remaining", "remaining", s.getRemaining(), "pool", s.getPool()));
		List<String> lore = new ArrayList<>();
		lore.add(Texts.line("menu.spend-exactly-points", "pool", s.getPool()));
		lore.add(Texts.line("menu.max-per-attribute", "max", s.getMaxRank()));
		lore.add(Texts.line("menu.cost-1-2-4"));
		meta.setLore(lore);
		i.setItemMeta(meta);
		return i;
	}

	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public ItemStack getAttributeConfirmItem(AttributesStage s) {
		if (s.getRemaining() == 0) {
			return getConfirmItem();
		}
		ItemStack i = new ItemStack(Material.GRAY_DYE, 1);
		ItemMeta meta = i.getItemMeta();
		meta.setDisplayName(Texts.line("menu.confirm-blocked"));
		List<String> lore = new ArrayList<>();
		lore.add(Texts.line("menu.spend-all-points-first", "remaining", s.getRemaining()));
		meta.setLore(lore);
		i.setItemMeta(meta);
		return i;
	}

	private ItemStack itemsAdderOrFallback(String itemsAdderPath, Material fallback) {
		try {
			ItemStack i = net.tfminecraft.tlibs.TLibs.getItemAPI().getCreator()
				.getItemsAdderItem(itemsAdderPath);
			if (i != null && i.getType() != Material.AIR) {
				return i;
			}
		} catch (Throwable ignored) {
			// fall through to vanilla
		}
		return new ItemStack(fallback, 1);
	}

	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	private ItemStack attributeActionItem(ItemStack base, String name, List<String> lore,
		String attr, String action) {
		ItemStack i = base.clone();
		ItemMeta meta = i.getItemMeta();
		if (meta == null) {
			return base;
		}
		meta.setDisplayName(name);
		meta.setLore(lore);
		NamespacedKey attrKey = new NamespacedKey(RPCharacters.plugin, "attr_id");
		NamespacedKey actionKey = new NamespacedKey(RPCharacters.plugin, "attr_action");
		meta.getPersistentDataContainer().set(attrKey, PersistentDataType.STRING, attr);
		meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, action);
		i.setItemMeta(meta);
		return i;
	}

	public ItemStack getAttributeMinusItem(String attr, AttributesStage s) {
		int rank = s.getRank(attr);
		String label = MmoCoreAttributeHelper.displayName(attr);
		List<String> lore = new ArrayList<>();
		if (rank <= 0) {
			lore.add(Texts.line("menu.already-0"));
		} else {
			lore.add(Texts.line("menu.refund-point-s", "amount", AttributesStage.costForRank(rank)));
		}
		boolean can = rank > 0;
		ItemStack base = can
			? itemsAdderOrFallback("mcicons:icon_down_blue", Material.RED_CONCRETE)
			: itemsAdderOrFallback("mcicons:icon_down_gray", Material.GRAY_CONCRETE);
		return attributeActionItem(
			base,
			Texts.line("menu.decrease", "label", label),
			lore,
			attr,
			"minus"
		);
	}

	public ItemStack getAttributePlusItem(String attr, AttributesStage s) {
		int rank = s.getRank(attr);
		String label = MmoCoreAttributeHelper.displayName(attr);
		List<String> lore = new ArrayList<>();
		if (rank >= s.getMaxRank()) {
			lore.add(Texts.line("menu.max-rank-reached"));
		} else {
			int cost = AttributesStage.costForRank(rank + 1);
			lore.add(Texts.line("menu.next-rank-costs", "cost", cost));
			if (s.getRemaining() < cost) {
				lore.add(Texts.line("menu.not-enough-points"));
			}
		}
		boolean can = rank < s.getMaxRank()
			&& s.getRemaining() >= AttributesStage.costForRank(rank + 1);
		ItemStack base = can
			? itemsAdderOrFallback("mcicons:icon_up_blue", Material.LIME_CONCRETE)
			: itemsAdderOrFallback("mcicons:icon_up_gray", Material.GRAY_CONCRETE);
		return attributeActionItem(
			base,
			Texts.line("menu.increase", "label", label),
			lore,
			attr,
			"plus"
		);
	}

	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public ItemStack getAttributeStatItem(String attr, AttributesStage s) {
		int rank = s.getRank(attr);
		String label = MmoCoreAttributeHelper.displayName(attr);
		ItemStack i = new ItemStack(Material.PAPER, Math.max(1, rank));
		ItemMeta meta = i.getItemMeta();
		meta.setDisplayName(t(RPTexts.RESET + Texts.code("warning") + label + " +" + rank));
		List<String> lore = new ArrayList<>();
		lore.add(Texts.line("menu.current-rank", "rank", rank, "max", s.getMaxRank()));
		if (rank < s.getMaxRank()) {
			lore.add(Texts.line("menu.next-costs", "amount", AttributesStage.costForRank(rank + 1)));
		}
		lore.add(Texts.line("menu.points-left", "remaining", s.getRemaining()));
		NamespacedKey attrKey = new NamespacedKey(RPCharacters.plugin, "attr_id");
		meta.getPersistentDataContainer().set(attrKey, PersistentDataType.STRING, attr);
		meta.setLore(lore);
		i.setItemMeta(meta);
		return i;
	}

	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	/** Confirm or Cancel, with the action and the character it applies to shown between them. */
	public void confirmView(Player player, ConfirmType type, RPCharacter character) {
		Inventory i = RPCharacters.plugin.getServer().createInventory(new RPCHolder(player, RPCHolder.Menu.CONFIRM), 27, Texts.menuTitle("menu.confirm-action"));
		i.setItem(11, createItemStack(Material.GREEN_CONCRETE, Texts.button("confirm")));
		i.setItem(13, getConfirmSubject(type, character));
		i.setItem(15, createItemStack(Material.RED_CONCRETE, Texts.button("cancel")));
		Integer slot = 0;
		while(slot < i.getSize()) {
			if(i.getItem(slot) == null) {
				ItemStack fill = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
				ItemMeta fm = fill.getItemMeta();
				fm.setDisplayName(t(RPTexts.MUTED + " "));
				fill.setItemMeta(fm);
				i.setItem(slot, fill);
			}
			slot++;
		}
		player.openInventory(i);
	}
	public String formatTime(Integer time) {
		Integer days = time / 1440;
		Integer remainderAfterDays = time % 1440;
		Integer hours = remainderAfterDays / 60;
		Integer minutes = remainderAfterDays % 60;

		String formattedTime = "";

		if (days > 0) {
			formattedTime += days + "d ";
		}
		if (hours > 0) {
			formattedTime += hours + "h ";
		}
		if (minutes > 0) {
			formattedTime += minutes + "m ";
		}
		if (days == 0 && hours == 0 && minutes == 0) {
			formattedTime = "0m";
		}

		return formattedTime.trim();
	}
	/** Says what Confirm will do and to whom, so a kill can't pass for a switch. */
	@SuppressWarnings("deprecation")
	public ItemStack getConfirmSubject(ConfirmType type, RPCharacter character) {
		String name = character == null || character.getName() == null || character.getName().isBlank()
				? Texts.plain("menu.this-character") : ClueFormatter.stripColor(character.getName());
		ItemStack i;
		List<String> lore = new ArrayList<>();
		switch (type) {
			case KILL -> {
				i = createItemStack(Material.IRON_AXE, Texts.line("menu.kill", "name", name));
				lore.add(Texts.line("menu.cannot-undone"));
				lore.add(Texts.line("menu.kill-staff-only"));
			}
			case SWITCH -> {
				i = createItemStack(Material.EMERALD, Texts.line("menu.switch", "name", name));
				lore.add(Texts.line("menu.put-cooldown-switching-again"));
			}
			default -> i = createItemStack(Material.TOTEM_OF_UNDYING, Texts.line("menu.revive", "name", name));
		}
		ItemMeta meta = i.getItemMeta();
		meta.setLore(lore);
		meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
		i.setItemMeta(meta);
		return i;
	}
	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public ItemStack createItemStack(Material m, String name) {
		ItemStack i = new ItemStack(m, 1);
		ItemMeta meta = i.getItemMeta();
		meta.setDisplayName(name);
		i.setItemMeta(meta);
		return i;
	}
	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public ItemStack getBackButton() {
		ItemStack i = new ItemStack(Material.BARRIER, 1);
		ItemMeta meta = i.getItemMeta();
		meta.setDisplayName(Texts.button("back"));
		i.setItemMeta(meta);
		return i;
	}
	public ItemStack getBackButton(String characterId) {
		ItemStack i = getBackButton();
		ItemMeta meta = i.getItemMeta();
		NamespacedKey key = new NamespacedKey(RPCharacters.plugin, CHARACTER_ID_KEY);
		meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, characterId);
		i.setItemMeta(meta);
		return i;
	}
	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public ItemStack createCancelItem(CharacterCreation cc) {
		ItemStack i = new ItemStack(Material.BARRIER, 1);
		ItemMeta meta = i.getItemMeta();
		List<String> lore = new ArrayList<>();
		net.tfminecraft.rpcharacters.paidchange.PendingPaidChange pending = cc != null ? cc.getPendingPaidChange() : null;
		if (pending != null) {
			meta.setDisplayName(Texts.button("cancel"));
			lore.add(Texts.line("menu.keep-choice", "label", pending.label()));
			if (pending.cents() > 0) {
				lore.add(Texts.line("menu.keep-refund", "amount", PaidChangeService.formatCents(pending.cents())));
			}
		} else if(cc != null) {
			meta.setDisplayName(Texts.line("menu.cancel-creation"));
		
			lore.add(Texts.line("menu.cancel-current-character-creation"));
			lore.add(Texts.line("menu.not-reversible"));
		} else{ 
			meta.setDisplayName(Texts.button("cancel"));
		
			lore.add(Texts.line("menu.cancel-edit"));
		}
		
		meta.setLore(lore);
		i.setItemMeta(meta);
		return i;
	}
	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public ItemStack getKillItem() {
		ItemStack i = new ItemStack(Material.IRON_AXE, 1);
		ItemMeta meta = i.getItemMeta();
		meta.setDisplayName(Texts.line("menu.kill-character"));
		List<String> lore = new ArrayList<String>();
		lore.add(Texts.line("menu.kill-explained"));
		lore.add(Texts.line("menu.kill-memorial"));
		lore.add(Texts.line("menu.kill-staff-only"));
		meta.setLore(lore);
		i.setItemMeta(meta);
		return i;
	}
	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public ItemStack getClassPickItem(RPCharacter c) {
		ItemStack item = new ItemStack(Material.NETHERITE_SWORD, 1);
		ItemMeta meta = item.getItemMeta();
		meta.setDisplayName(Texts.line("menu.class"));
		PlayerClass playerClass = c.hasMMOClass() ? MMOCore.plugin.classManager.get(c.getMMOClass()) : null;
		List<String> lore = new ArrayList<>();
		lore.add(summaryValue(playerClass == null ? Texts.line("menu.not-selected") : ClassPickService.className(playerClass)));
		lore.add(summaryValue(Texts.line("menu.click-choose-class-subclass")));
		meta.setLore(lore);
		meta.getPersistentDataContainer().set(new NamespacedKey(RPCharacters.plugin, OPEN_CLASS_PICK_KEY),
				PersistentDataType.BYTE, (byte) 1);
		meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
		item.setItemMeta(meta);
		return item;
	}

	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public ItemStack getWillItem(RPCharacter c) {
		ItemStack i = new ItemStack(Material.PAPER, 1);
		ItemMeta meta = i.getItemMeta();
		meta.setDisplayName(Texts.line("menu.will"));
		List<String> lore = new ArrayList<String>();
		lore.add(Texts.line(c.getWill().named() ? "menu.heir-named" : "menu.no-heir-named"));
		lore.add(Texts.line("menu.will-hint"));
		meta.setLore(lore);
		i.setItemMeta(meta);
		return i;
	}

	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public ItemStack getSwitchItem() {
		ItemStack i = new ItemStack(Material.EMERALD, 1);
		ItemMeta meta = i.getItemMeta();
		meta.setDisplayName(Texts.line("menu.switch-character"));
		List<String> lore = new ArrayList<String>();
		lore.add(Texts.line("menu.switch-explained"));
		lore.add(Texts.line("menu.put-cooldown-switching-again"));
		meta.setLore(lore);
		i.setItemMeta(meta);
		return i;
	}
	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public ItemStack getDescriptionItem(RPCharacter c) {
		ItemStack i = new ItemStack(Material.WRITABLE_BOOK, 1);
		ItemMeta meta = i.getItemMeta();
		meta.setDisplayName(Texts.line("menu.character-background"));
		List<String> lore = new ArrayList<String>();
		lore.add(t(RPTexts.MUTED + "------------------------"));
		lore.add(Texts.line("menu.background"));
		lore.add(RPTexts.spacer());
		for(String s : c.getDescription()) {
			lore.add(t(s.startsWith("§") || s.contains("#") ? s : RPTexts.MUTED + s));
		}
		lore.add(t(RPTexts.MUTED + "------------------------"));
		meta.setLore(lore);
		i.setItemMeta(meta);
		return i;
	}
	/**
	 * Whether the viewer may see this trait: a hidden one (TraitData.isHidden, such as another plugin's
	 * secret mark) only shows to the character's own player.
	 */
	static boolean shownTo(Player viewer, RPCharacter c, Trait trait) {
		return !trait.getTraitData().isHidden() || viewer != null && viewer.equals(c.getOwner());
	}

	/** The character's own player's view of {@link #traitLines(RPCharacter, Player)}. */
	public static List<String> traitLines(RPCharacter c) {
		return traitLines(c, c.getOwner());
	}

	/** Shown traits as legacy text: name, time left and type, without background traits or hidden ones the viewer may not see. */
	@SuppressWarnings("deprecation")
	public static List<String> traitLines(RPCharacter c, Player viewer) {
		List<String> lines = new ArrayList<>();
		for(Trait trait : c.getTraits()) {
			if(Cache.backgroundTraitTypes.contains(trait.getTraitData().getKey()) || !shownTo(viewer, c, trait)) continue;
			String key = trait.getTraitData().getKey();
			boolean injuryOrProsthetic = key != null
					&& (key.equalsIgnoreCase("injury") || key.equalsIgnoreCase("prosthetic"));
			String displayName = injuryOrProsthetic
					? TraitEffectResolver.resolveDisplayName(c, trait)
					: trait.getName();
			String remaining = "";
			if (trait.hasDuration()) {
				long remainingMs = c.getDurationRemainingMs(trait.getId());
				if (remainingMs < 0L) {
					remainingMs = trait.getDurationMs();
				}
				remaining = RPTexts.mutedParenthetical(TraitStateFormat.formatHoursRemaining(remainingMs));
			}
			lines.add(displayName + remaining + RPTexts.mutedParenthetical(WordUtils.capitalize(key)));
		}
		return lines;
	}

	/** The character's own player's view of {@link #getTraitsItem(RPCharacter, Player)}. */
	public ItemStack getTraitsItem(RPCharacter c) {
		return getTraitsItem(c, c.getOwner());
	}

	@SuppressWarnings("deprecation")
	public ItemStack getTraitsItem(RPCharacter c, Player viewer) {
		ItemStack i = new ItemStack(Material.GOLDEN_APPLE, 1);
		ItemMeta meta = i.getItemMeta();
		meta.setDisplayName(Texts.line("menu.character-traits"));
		List<String> lore = new ArrayList<String>();
		lore.add(t(RPTexts.MUTED + "------------------------"));
		lore.add(Texts.line("menu.traits"));
		lore.add(RPTexts.spacer());
		lore.addAll(traitLines(c, viewer));
		if (c.getStatus().equals(Status.ALIVE)) {
			lore.addAll(PermadeathService.computeRisk(c).toLoreLines());
		}
		lore.add(t(RPTexts.MUTED + "------------------------"));
		lore.add(Texts.line("menu.profession-exp"));
		for(ExperienceModifier m : c.getAttributeData().getExperienceModifiers()) {
			int amount = m.getModifier();
			if(amount > 0) {
				lore.add(t(RPTexts.MUTED + WordUtils.capitalize(m.getAlias()) + ": " + Texts.code("success") + amount + "%"));
			} else if(amount == 0) {
				lore.add(t(RPTexts.MUTED + WordUtils.capitalize(m.getAlias()) + ": " + Texts.code("warning") + amount + "%"));
			} else if(amount < 0){
				lore.add(t(RPTexts.MUTED + WordUtils.capitalize(m.getAlias()) + ": " + Texts.code("error") + amount + "%"));
			}
		}
		lore.add(t(RPTexts.MUTED + "------------------------"));
		lore.add(Texts.line("menu.click-trait-details"));
		meta.setLore(lore);
		NamespacedKey key = new NamespacedKey(RPCharacters.plugin, CHARACTER_ID_KEY);
		meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, c.getId());
		i.setItemMeta(meta);
		return i;
	}
	@SuppressWarnings("deprecation")
	public ItemStack getTraitInfoItem(Trait t, RPCharacter c) {
		ItemStack i = new ItemStack(Material.GREEN_CONCRETE, 1);
		ItemMeta meta = i.getItemMeta();
		meta.setDisplayName(TraitEffectResolver.resolveDisplayName(c, t));
		List<String> lore = new ArrayList<String>();
		for(String d : TraitEffectResolver.resolveDescription(c, t)) {
			lore.add(d);
		}
		if (t.hasDuration() && c.getDurationRemainingMs(t.getId()) >= 0L) {
			lore.add(Texts.line("menu.time-remaining", "time", TraitStateFormat.formatRemaining(c.getDurationRemainingMs(t.getId()))));
		}
		if (t.hasFuelTemplate() && c.getFuel(t.getId()) >= 0D) {
			lore.add(Texts.line("menu.fuel", "fuel", TraitStateFormat.formatFuel(c.getFuel(t.getId()), t.getFuelCapacity())));
		}
		lore.add(RPTexts.spacer());
		lore.add(Texts.line("menu.effects"));

		boolean hasEffects = false;
		AttributeData data = TraitEffectResolver.resolveAttributeData(c, t);
		for(AttributeModifier modifier : data.getModifiers()) {
			hasEffects = true;
			int amount = modifier.getAmount();
			if(amount > 0) {
				lore.add(t(RPTexts.MUTED + WordUtils.capitalize(modifier.getType()) + ": " + Texts.code("success") + "+" + amount));
			} else if(amount < 0) {
				lore.add(t(RPTexts.MUTED + WordUtils.capitalize(modifier.getType()) + ": " + Texts.code("error") + amount));
			} else {
				lore.add(t(RPTexts.MUTED + WordUtils.capitalize(modifier.getType()) + ": " + Texts.code("warning") + "0"));
			}
		}
		for(ExperienceModifier modifier : data.getExperienceModifiers()) {
			hasEffects = true;
			int amount = modifier.getModifier();
			if(amount > 0) {
				lore.add(t(RPTexts.MUTED + WordUtils.capitalize(modifier.getAlias()) + ": " + Texts.code("success") + "+" + amount + "%"));
			} else if(amount < 0) {
				lore.add(t(RPTexts.MUTED + WordUtils.capitalize(modifier.getAlias()) + ": " + Texts.code("error") + amount + "%"));
			} else {
				lore.add(t(RPTexts.MUTED + WordUtils.capitalize(modifier.getAlias()) + ": " + Texts.code("warning") + "0%"));
			}
		}
		for(PotionData potion : TraitEffectResolver.resolvePotionEffects(c, t)) {
			hasEffects = true;
			lore.add(Texts.line("menu.3s", "replace", WordUtils.capitalize(potion.getId().replace("_", " ")), "amplifier", (potion.getAmplifier() + 1)));
		}
		if(!hasEffects) {
			lore.add(Texts.line("menu.no-direct-effects"));
		}

		NamespacedKey key = new NamespacedKey(RPCharacters.plugin, CHARACTER_ID_KEY);
		meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, c.getId());
		meta.setLore(lore);
		i.setItemMeta(meta);
		return i;
	}
	public ItemStack getCharacterItem(RPCharacter c, boolean click) {
		return getCharacterItem(c, click, false);
	}

	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public ItemStack getCharacterItem(RPCharacter c, boolean click, boolean overLimit) {
		PlayerData pd = PlayerManager.get(c.getOwner());
		ItemStack i = new ItemStack(Material.ENDER_PEARL, 1);
		ItemMeta meta = i.getItemMeta();
		meta.setDisplayName(Texts.line("menu.character", "name", c.getName()));
		List<String> lore = new ArrayList<String>();
		lore.add(RPTexts.spacer());
		if (!click) {
			String display = DisplayIdentityService.resolveDisplayTab(c);
			if (display != null && !display.isBlank()) {
				lore.add(Texts.line("menu.display", "display", display));
			}
			if (c.getAlias() != null && !c.getAlias().isBlank()) {
				lore.add(Texts.line("menu.name", "name", c.getName()));
			}
		}
		lore.add(RPTexts.labeled("Race: ", c.getRace().getName()));
		if (!click) {
			lore.add(Texts.line("menu.gender", "gender", PersonaService.resolveGender(c)));
			lore.add(Texts.line("menu.age", "age", PersonaService.resolveAge(c)));
			lore.add(Texts.line("menu.birthday", "birthday", PersonaService.resolveBirthday(c)));
		}
		lore.add(Texts.line("menu.status", "status", c.getStatus().toString()));
		if (!click) {
			lore.add(Texts.line("menu.created", "time", AgeFormatter.formatAge(c.getAgeSeconds())));
		}
		if (!click && c.getOwner() != null && c.getOwner().hasPermission(Cache.personaCharacterHiddenPermission)) {
			if (c.getSlug() != null && !c.getSlug().isBlank()) {
				lore.add(Texts.line("menu.id", "id", c.getSlug()));
			}
			if (c.isHidden()) {
				lore.add(Texts.line("menu.hidden-tab-list"));
			}
		}
		if (!click) {
			String description = PersonaService.resolveDescription(c);
			if (description != null && !description.isBlank()) {
				lore.add(RPTexts.spacer());
				lore.add(Texts.line("menu.description"));
				for (String line : ClueFormatter.wrapLore(RPTexts.MUTED + description)) {
					lore.add(t(line));
				}
			}
		}
		lore.add(RPTexts.spacer());
		if(click) {
			lore.add(Texts.line("menu.click-details"));
			if (overLimit) {
				lore.add(Texts.line("menu.over-slot-limit"));
			}
			if(c.isActive()) {
				meta.addEnchant(Enchantment.UNBREAKING, 1, true);
				meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
			}
		}
		lore.add(RPTexts.spacer());
		if(PermissionGroupService.hasCharacterSwitchCooldown(c.getOwner(), pd)) {
			lore.add(Texts.line("menu.cooldown", "time", formatTime(PermissionGroupService.getRemainingCooldownMinutes(c.getOwner(), pd))));
		}
		NamespacedKey key = new NamespacedKey(RPCharacters.plugin, "character_id");
		meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, c.getId());
		NamespacedKey oKey = new NamespacedKey(RPCharacters.plugin, "owner");
		meta.getPersistentDataContainer().set(oKey, PersistentDataType.STRING, c.getOwner().getName());
		meta.setLore(lore);
		i.setItemMeta(meta);
		return i;
	}
	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public ItemStack getDeadCharactersItem(PlayerData pd) {
		ItemStack i = new ItemStack(Material.SKELETON_SKULL, 1);
		int count = pd.getCharacters(Status.DEAD).size();
		ItemMeta meta = i.getItemMeta();
		meta.setDisplayName(Texts.line("menu.dead-characters-count", "count", count));
		List<String> lore = new ArrayList<String>();
		lore.add(Texts.line("menu.click-view-dead-characters"));
		meta.setLore(lore);
		NamespacedKey oKey = new NamespacedKey(RPCharacters.plugin, "owner");
		meta.getPersistentDataContainer().set(oKey, PersistentDataType.STRING, pd.getPlayer().getName());
		i.setItemMeta(meta);
		return i;
	}
	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public ItemStack getEmptyCharacterItem(PlayerData pd) {
		ItemStack i = new ItemStack(Material.YELLOW_CONCRETE, 1);
		ItemMeta meta = i.getItemMeta();
		meta.setDisplayName(Texts.line("menu.empty-slot"));
		List<String> lore = new ArrayList<String>();
		lore.add(Texts.line("menu.click-create-new-character"));
		if(PermissionGroupService.hasCharacterSwitchCooldown(pd.getPlayer(), pd)) {
			lore.add(RPTexts.spacer());
			lore.add(Texts.line("menu.cooldown", "time", formatTime(PermissionGroupService.getRemainingCooldownMinutes(pd.getPlayer(), pd))));
		}
		meta.setLore(lore);
		i.setItemMeta(meta);
		return i;
	}

	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public ItemStack getLockedCharacterItem(Player player, int slotIndex) {
		ItemStack i = new ItemStack(Material.BARRIER, 1);
		ItemMeta meta = i.getItemMeta();
		meta.setDisplayName(Texts.line("menu.slot-locked"));
		List<String> lore = new ArrayList<>();
		lore.add(CharacterSlotService.getUnlockRequirementLore(slotIndex));
		meta.setLore(lore);
		i.setItemMeta(meta);
		return i;
	}

	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public ItemStack getReviveItem(boolean canRevive, int aliveCount, int maxSlots) {
		ItemStack i = new ItemStack(canRevive ? Material.TOTEM_OF_UNDYING : Material.GRAY_DYE, 1);
		ItemMeta meta = i.getItemMeta();
		meta.setDisplayName(Texts.line(canRevive ? "menu.revive-character" : "menu.cannot-revive"));
		List<String> lore = new ArrayList<>();
		if (canRevive) {
			lore.add(Texts.line("menu.restore-character-alive-status"));
			lore.add(Texts.line("menu.owner-slots", "alive", aliveCount, "max", maxSlots));
		} else {
			lore.add(Texts.line("menu.owner-no-free-character"));
			lore.add(Texts.line("menu.slots", "alive", aliveCount, "max", maxSlots));
		}
		meta.setLore(lore);
		i.setItemMeta(meta);
		return i;
	}
	@SuppressWarnings("deprecation")
	public ItemStack getPlayerHead(Player p) {
		ItemStack i = RPCharacters.getSkull(p);
		SkullMeta m = (SkullMeta) i.getItemMeta();
		if (m == null) {
			return i;
		}
		m.setDisplayName(t(RPTexts.MUTED + p.getName()));
		List<String> lore = new ArrayList<String>();
		lore.add(Texts.line("menu.character-profile", "player", p.getName()));
		PlayerData pd = PlayerManager.get(p);
		if (pd != null) {
			lore.add(Texts.line("menu.member", "time", AgeFormatter.formatAge(pd.getAgeSeconds())));
		}
		if (pd != null && pd.isEighteen()) {
			lore.add(Texts.line("menu.real-age-18"));
		} else {
			lore.add(Texts.line("menu.real-age-below-18"));
		}
		m.setLore(lore);
		i.setItemMeta(m);
		return i;
	}
	
	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public ItemStack getConfirmItem() {
		ItemStack i = new ItemStack(Material.LIME_DYE, 1);
		ItemMeta meta = i.getItemMeta();
		meta.setDisplayName(Texts.line("menu.confirm-2"));
		i.setItemMeta(meta);
		return i;
	}
	
	@SuppressWarnings("deprecation")
	public ItemStack getSelectableItem(Player p, SelectionStage stage, SelectableItem s, CharacterCreation cc) {
		ItemStack i = new ItemStack(Material.BARRIER, 1);
		if (s.isSelected()) {
			i.setType(Material.GREEN_CONCRETE);
		} else {
			i.setType(Material.RED_CONCRETE);
		}
		ItemMeta meta = i.getItemMeta();
		meta.setDisplayName(s.getName());
		if(s.getType().equalsIgnoreCase("race")) {
			Race r = RaceLoader.getByString(s.getId());
			List<String> lore = new ArrayList<>();
			for(String d : r.getDesc()) {
				lore.add(d);
			}
			if(r.getRaceData().getAttributeData().hasModifiers()) {
				lore.add(RPTexts.spacer());
				addModifiers(p, lore, r.getRaceData().getAttributeData(), cc);
				lore.add(RPTexts.spacer());
			}
			meta.setLore(lore);
		} else if(s.getType().equalsIgnoreCase("trait")) {
			Trait t = TraitLoader.getByString(s.getId());
			List<String> lore = new ArrayList<>();
			RPCharacter viewer = cc != null ? cc.getCharacter() : null;
			if (viewer == null) {
				PlayerData pd = PlayerManager.get(p);
				if (pd != null && pd.hasActiveCharacter()) {
					viewer = pd.getActiveCharacter();
				}
			}
			for(String d : TraitEffectResolver.resolveDescription(viewer, t)) {
				lore.add(d);
			}
			if(t.getTraitData().hasDependency()) {
				Dependency d = t.getTraitData().getDependency();
				lore.add(t(RPTexts.MUTED + "------------------------"));
				if("all".equalsIgnoreCase(d.getMode())) {
					lore.add(Texts.line("menu.requires-all-these"));
				} else if("one-or-more".equalsIgnoreCase(d.getMode())) {
					lore.add(Texts.line("menu.requires-least-one-these"));
				}
				for(String dep : d.getDependencies()) {
					lore.add(RPTexts.lore(WordUtils.capitalize(dep)));
				}
				lore.add(t(RPTexts.MUTED + "------------------------"));
			}
			if(t.getTraitData().hasExclusives()) {
				lore.add(t(RPTexts.MUTED + "------------------------"));
				lore.add(Texts.line("menu.mutually-exclusive"));
				for(String e : t.getTraitData().getExclusive()) {
					lore.add(RPTexts.lore(WordUtils.capitalize(e)));
				}
				lore.add(t(RPTexts.MUTED + "------------------------"));
			}
			AttributeData traitAttributes = TraitEffectResolver.resolveAttributeData(viewer, t);
			if(traitAttributes.hasModifiers()) {
				lore.add(RPTexts.spacer());
				addModifiers(p, lore, traitAttributes, cc);
				lore.add(RPTexts.spacer());
			}
			if(t.getTraitData().hasCost()) {
				lore.add(Texts.line("menu.cost", "cost", t.getTraitData().getCost()));
				lore.add(RPTexts.spacer());
			}
			if (t.hasFuelTemplate()) {
				lore.add(Texts.line("menu.requires-arcane-fuel-stay"));
				lore.add(RPTexts.spacer());
			}
			if(stage != null && stage.hasPoints()) {
				lore.add(Texts.line("menu.unspent-points", "points", stage.getPoints()));
			}
			meta.setLore(lore);
		} else if(s.getType().equalsIgnoreCase("class")) {
			PlayerClass playerClass = MMOCore.plugin.classManager.get(s.getId());
			if (playerClass != null && playerClass.getIcon() != null && playerClass.getIcon().getType() != Material.AIR) {
				i = playerClass.getIcon().clone();
			}
			ItemMeta classMeta = i.getItemMeta();
			if (classMeta != null) {
				String nameColour = s.isSelected() ? Texts.code("success") : RPTexts.WHITE;
				classMeta.setDisplayName(t(RPTexts.RESET + nameColour + s.getName()));
				List<String> lore = new ArrayList<>();
				if (playerClass != null) {
					lore.addAll(MmoCoreClassGuiHelper.buildClassLore(playerClass));
				}
				if (s.isSelected()) {
					lore.add(RPTexts.spacer());
					lore.add(Texts.line("menu.selected"));
				}
				classMeta.setLore(lore);
				i.setItemMeta(classMeta);
			}
			return i;
		}
		i.setItemMeta(meta);
		return i;
	}
	
	@SuppressWarnings("deprecation")
	public void addModifiers(Player p, List<String> lore, AttributeData data, CharacterCreation cc) {
		if (data == null) {
			return;
		}
		AttributeData current = null;
		if(cc != null) {
			current = cc.getTempData();
		} else {
			if(!PlayerManager.get(p).hasActiveCharacter()) return;
			current = PlayerManager.get(p).getActiveCharacter().getAttributeData();
		}
		if (current == null) {
			return;
		}
		for(AttributeModifier m : data.getModifiers()) {
			int added = m.getAmount();
			if (added == 0) {
				continue;
			}
			int displayAmount = Math.max(0, current.getAmount(m));
			if(added > 0) {
				lore.add(t(RPTexts.MUTED + WordUtils.capitalize(m.getType()) + ": " + displayAmount + " " + Texts.code("success") + "(+" + added + ")"));
			} else {
				lore.add(t(RPTexts.MUTED + WordUtils.capitalize(m.getType()) + ": " + displayAmount + " " + Texts.code("error") + "(" + added + ")"));
			}
		}
		for(ExperienceModifier m : data.getExperienceModifiers()) {
			int added = m.getModifier();
			if (added == 0) {
				continue;
			}
			int displayAmount = Math.max(0, current.getAmount(m));
			if(added > 0) {
				lore.add(t(RPTexts.MUTED + WordUtils.capitalize(m.getAlias()) + ": " + displayAmount + Texts.code("warning") + "% "
						+ Texts.code("success") + "(+" + added + Texts.code("warning") + "%" + Texts.code("success") + ")"));
			} else {
				lore.add(t(RPTexts.MUTED + WordUtils.capitalize(m.getAlias()) + ": " + displayAmount + Texts.code("warning") + "% "
						+ Texts.code("error") + "(" + added + Texts.code("warning") + "%" + Texts.code("error") + ")"));
			}
		}
	}
}
