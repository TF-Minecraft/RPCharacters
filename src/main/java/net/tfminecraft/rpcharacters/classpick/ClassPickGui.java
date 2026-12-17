package net.tfminecraft.rpcharacters.classpick;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import net.Indyuce.mmocore.api.player.profess.PlayerClass;
import net.tfminecraft.rpcharacters.classpick.ClassPickService.Option;
import net.tfminecraft.rpcharacters.classpick.ClassPickService.Result;
import net.tfminecraft.rpcharacters.classpick.ClassPickService.Status;
import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.mmocore.MmoCoreClassGuiHelper;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.utils.RPTexts;
import net.tfminecraft.rpcharacters.utils.Texts;

/**
 * Separate base-class and current-class subclass windows.
 * The first click on a class marks it, the second click picks it.
 */
public final class ClassPickGui {
	static final int SIZE = 54;
	static final int INFO_SLOT = 4;
	static final int CLOSE_SLOT = 49;
	static final int NAV_SLOT = 48;
	private static final int[] OPTION_SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25,
			28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};

	private ClassPickGui() {}

	public static final class Holder implements InventoryHolder {
		private final Map<Integer, String> classBySlot = new HashMap<>();
		private final Set<Integer> choosable = new HashSet<>();
		private String pending;
		private Inventory inventory;
		private boolean subclasses;

		@Override
		public Inventory getInventory() {
			return inventory;
		}

		String getPending() {
			return pending;
		}
	}

	public static void open(Player player) {
		open(player, false);
	}

	public static void openSubclasses(Player player) {
		open(player, true);
	}

	private static void open(Player player, boolean subclasses) {
		Status blocked = ClassPickService.blocker(player);
		if (blocked != null) {
			RPTexts.send(player, ClassPickService.message(new Result(blocked, null, BigDecimal.ZERO, null)));
			return;
		}
		Holder holder = new Holder();
		holder.subclasses = subclasses;
		holder.inventory = Bukkit.createInventory(holder, SIZE,
				Texts.menuTitle(subclasses ? "class-menu.subclass-title" : "class-menu.title"));
		render(holder, player);
		player.openInventory(holder.inventory);
	}

	static void render(Holder holder, Player player) {
		RPCharacter character = PlayerManager.get(player).getActiveCharacter();
		int level = net.Indyuce.mmocore.api.player.PlayerData.get(player).getLevel();
		Inventory inventory = holder.inventory;
		inventory.clear();
		holder.classBySlot.clear();
		holder.choosable.clear();
		List<Option> options = holder.subclasses ? ClassPickService.subclassOptions(character)
				: ClassPickService.baseClasses().stream().map(base -> new Option(base, null, 0)).toList();
		for (int index = 0; index < Math.min(options.size(), OPTION_SLOTS.length); index++) {
			place(holder, OPTION_SLOTS[index], options.get(index), character, level);
		}
		inventory.setItem(NAV_SLOT, simpleItem(Material.ARROW,
				holder.subclasses ? Texts.line("class-menu.classes") : Texts.line("class-menu.subclasses"),
				List.of(Texts.line(holder.subclasses ? "class-menu.choose-base-class"
						: "class-menu.view-subclasses"))));
		if (holder.subclasses && options.isEmpty()) {
			inventory.setItem(22, simpleItem(Material.PAPER, Texts.line("class-menu.no-subclasses-available"),
					List.of(Texts.line("class-menu.choose-base-class-subclasses"))));
		}
		inventory.setItem(INFO_SLOT, infoItem(character, level));
		inventory.setItem(CLOSE_SLOT, simpleItem(Material.BARRIER, Texts.errorText("class-menu.close"), List.of()));
		for (int slot = 0; slot < SIZE; slot++) {
			if (inventory.getItem(slot) == null) {
				inventory.setItem(slot, simpleItem(Material.GRAY_STAINED_GLASS_PANE, RPTexts.MUTED + " ", List.of()));
			}
		}
	}

	private static void place(Holder holder, int slot, Option option, RPCharacter character, int level) {
		String classId = option.playerClass().getId();
		boolean current = classId.equalsIgnoreCase(character.getMMOClass());
		// A subclass replaces its base class, so the base is not "current" but is still the player's path.
		PlayerClass subclass = option.isSubclass() ? null : ClassPickService.subclassOf(character, option.playerClass());
		boolean unlocked = level >= option.requiredLevel();
		holder.classBySlot.put(slot, classId);
		if (!current && unlocked) {
			holder.choosable.add(slot);
		}
		List<String> lore = new ArrayList<>();
		if (option.isSubclass()) {
			lore.add(Texts.line("class-menu.subclass", "class", ClassPickService.className(option.base())));
		}
		lore.addAll(MmoCoreClassGuiHelper.buildClassLore(option.playerClass()));
		lore.add(RPTexts.spacer());
		boolean pending = classId.equals(holder.pending);
		if (current) {
			lore.add(Texts.successText("class-menu.current-class"));
		} else if (!unlocked) {
			lore.add(Texts.errorText("class-menu.unlocks-level", "level", option.requiredLevel()));
		} else {
			if (subclass != null) {
				String name = ClassPickService.className(subclass);
				lore.add(Texts.successText("class-menu.class-via", "name", name));
				lore.add(Texts.errorText("class-menu.picking-removes-subclass", "name", name));
			}
			lore.add(Texts.line("class-menu.cost", "amount", ClassPickService.priceText(ClassPickService.price(character, option))));
			String pathSwitch = ClassPickService.pathSwitchNote(character, option);
			if (pathSwitch != null) {
				lore.add(pathSwitch);
			}
			lore.add(pending ? Texts.line("class-menu.click-again-confirm") : Texts.line("class-menu.click-choose"));
		}
		ItemStack icon = option.playerClass().getIcon();
		ItemStack item = icon == null || icon.getType() == Material.AIR ? new ItemStack(Material.PAPER) : icon.clone();
		decorate(item, ClassPickService.className(option.playerClass()), lore, pending || current || subclass != null);
		holder.inventory.setItem(slot, item);
	}

	private static ItemStack infoItem(RPCharacter character, int level) {
		PlayerClass current = character.hasMMOClass()
				? net.Indyuce.mmocore.MMOCore.plugin.classManager.get(character.getMMOClass())
				: null;
		List<String> lore = new ArrayList<>();
		lore.add(Texts.line("class-menu.class-name", "class",
				current == null ? Texts.plain("class-menu.no-class") : ClassPickService.className(current)));
		lore.add(Texts.line("class-menu.level", "level", level));
		lore.addAll(ClassPickService.pricingLore(character, RPTexts.spacer()));
		return simpleItem(Material.BOOK, Texts.line("class-menu.class"), lore);
	}

	private static ItemStack simpleItem(Material material, String name, List<String> lore) {
		ItemStack item = new ItemStack(material);
		decorate(item, name, lore, false);
		return item;
	}

	@SuppressWarnings("deprecation")
	private static void decorate(ItemStack item, String name, List<String> lore, boolean glint) {
		ItemMeta meta = item.getItemMeta();
		meta.setDisplayName(RPTexts.formatGui(RPTexts.RESET + name));
		List<String> formatted = new ArrayList<>();
		for (String line : lore) {
			formatted.add(RPTexts.formatGui(RPTexts.RESET + line));
		}
		meta.setLore(formatted);
		if (glint) {
			meta.setEnchantmentGlintOverride(true);
		}
		item.setItemMeta(meta);
	}

	public static void click(Player player, Holder holder, int slot) {
		if (slot == NAV_SLOT) {
			open(player, !holder.subclasses);
			return;
		}
		if (slot == CLOSE_SLOT) {
			player.closeInventory();
			return;
		}
		String classId = holder.classBySlot.get(slot);
		if (classId == null) {
			return;
		}
		if (holder.choosable.contains(slot) && !classId.equals(holder.pending)) {
			holder.pending = classId;
			render(holder, player);
			player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BIT, 1f, 1f);
			return;
		}
		holder.pending = null;
		Result result = ClassPickService.choose(player, classId);
		RPTexts.send(player, ClassPickService.message(result));
		if (result.status() == Status.CHOSEN) {
			player.closeInventory();
			player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
			return;
		}
		player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
		if (ClassPickService.blocker(player) != null) {
			player.closeInventory();
		} else {
			render(holder, player);
		}
	}
}
