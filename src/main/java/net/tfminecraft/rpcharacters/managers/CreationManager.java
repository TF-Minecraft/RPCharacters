package net.tfminecraft.rpcharacters.managers;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Set;

import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitRunnable;

import net.tfminecraft.rpcharacters.Permissions;
import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.classpick.ClassPickGui;
import net.tfminecraft.rpcharacters.classpick.ClassPickService;
import net.tfminecraft.rpcharacters.creation.CharacterCreation;
import net.tfminecraft.rpcharacters.creation.Dependency;
import net.tfminecraft.rpcharacters.creation.Stage;
import net.tfminecraft.rpcharacters.creation.SummaryEditSupport;
import net.tfminecraft.rpcharacters.creation.StageEditLock;
import net.tfminecraft.rpcharacters.creation.stages.AttributesStage;
import net.tfminecraft.rpcharacters.creation.stages.ClueStage;
import net.tfminecraft.rpcharacters.creation.stages.InfoStage;
import net.tfminecraft.rpcharacters.creation.stages.QuestionStage;
import net.tfminecraft.rpcharacters.creation.stages.SelectionStage;
import net.tfminecraft.rpcharacters.creation.stages.SetterStage;
import net.tfminecraft.rpcharacters.creation.stages.SummaryStage;
import net.tfminecraft.rpcharacters.holder.RPCHolder;
import net.tfminecraft.rpcharacters.loaders.StageLoader;
import net.tfminecraft.rpcharacters.loaders.TraitLoader;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.objects.SelectableItem;
import net.tfminecraft.rpcharacters.objects.trait.Trait;
import net.tfminecraft.rpcharacters.paidchange.PaidChangeService;
import net.tfminecraft.rpcharacters.utils.PlaytimeGate;
import net.tfminecraft.rpcharacters.utils.ProstheticTraitRules;
import net.tfminecraft.rpcharacters.utils.RPTexts;
import net.tfminecraft.rpcharacters.utils.Texts;
import net.tfminecraft.rpcharacters.enums.CreationGuiContext;
import net.tfminecraft.rpcharacters.persona.CharacterSlotService;
import net.tfminecraft.rpcharacters.persona.PermissionGroupService;
import net.tfminecraft.rpcharacters.enums.Status;

public class CreationManager implements Listener{
	public static java.util.Map<Player, CharacterCreation> activeCreators = java.util.Collections.synchronizedMap(new HashMap<>());
	private static final String SUMMARY_ACTION_KEY = "summary_action";
	
	public static void initiateCreation(Player p) {
		if (activeCreators.containsKey(p)) {
			CharacterCreation session = activeCreators.get(p);
			if (session.getWizard() != null) session.getWizard().resume();
			else creationFeedback(p, Texts.errorText("creation.already-active-character-session"));
			return;
		}
		PlayerData pd = PlayerManager.get(p);
		var bodies = RPCharacters.getCharacterBodies();
        if (bodies != null && bodies.isSelecting(p) && !bodies.isReadyToChoose(p)) {
            creationFeedback(p, Texts.errorText("creation.wait-character-selection-finish"));
            return;
        }
		if (bodies != null && bodies.hasLiveBody(p)) {
			bodies.requestSwitch(pd, null);
			return;
		}
		if (!CharacterSlotService.hasFreeSlot(p, pd)) {
			creationFeedback(p, Texts.errorText("creation.dont-free-character-slot"));
			p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
			return;
		}
		// Prefer landing any waiting web creates before opening in-game creator.
		net.tfminecraft.rpcharacters.ingest.CharacterIngestService.tryPullForPlayerAsync(
			net.tfminecraft.rpcharacters.RPCharacters.plugin, p.getUniqueId()
		);
		if(PermissionGroupService.hasCharacterSwitchCooldown(p, pd) && pd.getCharacters(Status.ALIVE).size() > 0 && !p.hasPermission("rpcharacters.no_cooldown")) {
			creationFeedback(p, Texts.errorText("creation.cooldown-switching-characters"));
			p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
			return;
		}
		if (!Permissions.isAdmin(p) && net.tfminecraft.rpcharacters.evilrp.EvilRpService.blocksCharacterSwitch(p)) {
			creationFeedback(p, net.tfminecraft.rpcharacters.evilrp.EvilRpService.switchBlockedMessage(p));
			p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
			return;
		}
		CharacterCreation cc = CharacterCreation.startWizard(p);
		cc.setCanNext(false);
		activeCreators.put(p, cc);
	}

	private static void creationFeedback(Player player, String message) {
		var bodies = RPCharacters.getCharacterBodies();
		if (bodies != null && bodies.isSelecting(player)) bodies.feedback(player, message);
		else RPTexts.send(player, message);
	}

	public static void initiateStagePreview(Player p, String stageId) {
		if (p == null) {
			return;
		}
		if (activeCreators.containsKey(p)) {
			Texts.error(p, "creation.already-active-character-session");
			p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
			return;
		}
		CharacterCreation.forStagePreview(p, stageId);
	}

	public static void initiateEdit(Player p) {
		if (activeCreators.containsKey(p)) {
			CharacterCreation existing = activeCreators.get(p);
			if (existing != null && existing.isPreview()) {
				Texts.error(p, "creation.busy-previewing-stage");
			} else {
				Texts.error(p, "creation.already-active-character-session");
			}
			p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
			return;
		}
		PlayerData pd = PlayerManager.get(p);
		if (pd == null || !pd.hasActiveCharacter()) {
			Texts.error(p, "creation.no-active-character-edit");
			p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
			return;
		}
		CharacterCreation cc = CharacterCreation.forEdit(p, pd.getActiveCharacter());
		activeCreators.put(p, cc);
		cc.openSummary();
	}

	public static void initiateEditEntry(Player p, String entryKey) {
		if (entryKey == null || entryKey.isBlank()) {
			initiateEdit(p);
			return;
		}
		String stageId = SummaryEditSupport.resolveStageId(entryKey);
		if ("clues".equalsIgnoreCase(stageId)) {
			CharacterCreation cc = activeCreators.get(p);
			if (cc == null) {
				PlayerData pd = PlayerManager.get(p);
				if (pd == null || !pd.hasActiveCharacter()) {
					Texts.error(p, "creation.no-active-character-edit");
					p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
					return;
				}
				cc = CharacterCreation.forEdit(p, pd.getActiveCharacter());
				activeCreators.put(p, cc);
			} else {
				if (cc.isPreview()) {
					Texts.error(p, "creation.busy-previewing-stage");
					return;
				}
				if (p.getOpenInventory() != null
						&& p.getOpenInventory().getTopInventory() != null
						&& p.getOpenInventory().getTopInventory().getHolder() instanceof RPCHolder holder) {
					holder.override();
				}
			}
			InventoryManager inv = new InventoryManager();
			CreationGuiContext context = cc.isEditing() ? CreationGuiContext.EDIT_SUMMARY : CreationGuiContext.CREATION_SUMMARY;
			inv.cluesView(p, cc.getCharacter(), context, cc);
			return;
		}
		if (stageId == null) {
			Texts.error(p, "creation.unknown-edit-option");
			return;
		}
		Stage stage = StageLoader.getById(stageId);
		PlayerData pd = PlayerManager.get(p);
		if (pd == null || !pd.hasActiveCharacter()) {
			Texts.error(p, "creation.no-active-character-edit");
			return;
		}
		if (isClassStage(stage) && net.tfminecraft.rpcharacters.classpick.ClassUnlocks.isLockedIn(pd.getActiveCharacter())) {
			Texts.error(p, "creation.class-bound-character-cant");
			return;
		}
		if (StageEditLock.isSealed(stage, pd.getActiveCharacter())) {
			RPTexts.send(p, StageEditLock.sealedMessage());
			return;
		}
		if (stage != null && !StageEditLock.canEdit(p, stage, pd.getActiveCharacter())
				&& !PaidChangeService.canPayToOpen(stage)) {
			Texts.error(p, "creation.choice-locked-no-longer");
			return;
		}
		if (!activeCreators.containsKey(p)) {
			CharacterCreation cc = CharacterCreation.forEdit(p, pd.getActiveCharacter());
			activeCreators.put(p, cc);
			cc.jumpToStageForEdit(stageId);
			if (!cc.isEditingFromSummary()) {
				// Nothing opened (e.g. the player could not pay), so don't leave a session with no GUI.
				activeCreators.remove(p, cc);
			}
			return;
		}
		CharacterCreation existing = activeCreators.get(p);
		if (existing.isPreview()) {
			Texts.error(p, "creation.busy-previewing-stage");
			return;
		}
		if (!existing.isEditing()) {
			Texts.error(p, "creation.busy-creating-character");
			return;
		}
		existing.jumpToStageForEdit(stageId);
	}

	public static RPCharacter resolveCharacter(Player player, String characterId) {
		CharacterCreation cc = activeCreators.get(player);
		if (cc != null && cc.getCharacter().getId().equals(characterId)) {
			return cc.getCharacter();
		}
		PlayerData pd = PlayerManager.get(player);
		return pd != null ? pd.getCharacterById(characterId) : null;
	}

	public static boolean isDraftCharacter(Player player, String characterId) {
		CharacterCreation cc = activeCreators.get(player);
		return cc != null && !cc.isEditing() && !cc.isPreview()
				&& cc.getCharacter().getId().equals(characterId);
	}

	public static void sendChatBlockedDuringCreationHint(Player player) {
		CharacterCreation creation = activeCreators.get(player);
		if (creation != null && creation.getWizard() != null) {
			return;
		}
		Texts.error(player, "creation.chat-blocked-during-character");
		Texts.info(player, "creation.type-rpcharacter-help-guidance");
	}

	public static boolean isChatInputStage(Player player) {
		CharacterCreation cc = activeCreators.get(player);
		if (cc == null) {
			return false;
		}
		if (cc.getWizard() != null) return false;
		Stage stage = cc.getActiveStage();
		return stage instanceof QuestionStage
				|| stage instanceof SetterStage
				|| stage instanceof ClueStage;
	}
	
	// Retain Bukkit chat-event ordering and String message semantics for existing integrations.
	@SuppressWarnings("deprecation")
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void chatEvent(AsyncPlayerChatEvent event) {
		Player player = event.getPlayer();
		CharacterCreation cc = activeCreators.get(player);
		if (cc == null) {
			return;
		}
		if (ClueInputManager.isPending(player)) {
			return;
		}
		event.setCancelled(true);
		if (cc.getWizard() != null) {
			sendChatBlockedDuringCreationHint(player);
			return;
		}
		Stage activeStage = cc.getActiveStage();
		String message = event.getMessage();
		new BukkitRunnable() {
			@Override
			public void run() {
				// Serialize submissions and never apply queued input to a different stage/session.
				if (activeCreators.get(player) != cc || cc.isCancelled()
						|| cc.getActiveStage() != activeStage) return;
				if (activeStage instanceof QuestionStage) {
					cc.answerQuestion(message);
				} else if (activeStage instanceof SetterStage setter) {
					setter.finish(message, player, cc);
				} else if (activeStage instanceof ClueStage clue) {
					clue.finish(message, player, cc);
				} else {
					sendChatBlockedDuringCreationHint(player);
				}
			}
		}.runTask(RPCharacters.plugin);
	}

	public static void next(Player p) {
		if(activeCreators.containsKey(p)) {
			CharacterCreation cc = activeCreators.get(p);
			if (cc.getActiveStage() instanceof InfoStage info) {
				info.stopMessages();
				p.resetTitle();
			}
			if (cc.isEditingFromSummary()) {
				cc.returnToSummary();
				return;
			}
			activeCreators.get(p).runStage();
		}
	}

	public static void back(Player p) {
		if (ClueInputManager.isPending(p)) {
			String characterId = ClueInputManager.getPendingCharacterId(p);
			ClueInputManager.cancel(p);
			leaveClueInput(p, characterId);
			return;
		}
		if (!activeCreators.containsKey(p)) {
			Texts.error(p, "creation.dont-active-creator");
			return;
		}
		activeCreators.get(p).goBack();
	}

	/** Returns a player who gave up typing a clue to where they started it. */
	static void leaveClueInput(Player p, String characterId) {
		Texts.info(p, "creation.clue-input-cancelled");
		CharacterCreation cc = activeCreators.get(p);
		RPCharacter character = characterId == null ? null : resolveCharacter(p, characterId);
		if (cc == null) {
			if (character != null) new InventoryManager().cluesView(p, character);
			return;
		}
		if (character != null && (isDraftCharacter(p, characterId) || cc.isEditing())) {
			CreationGuiContext context = cc.isEditing()
					? CreationGuiContext.EDIT_SUMMARY
					: CreationGuiContext.CREATION_SUMMARY;
			new InventoryManager().cluesView(p, character, context, cc);
		} else if (cc.getWizard() != null) {
			// The clue was for another character: stay on the current creation step.
			cc.getWizard().resume();
		} else {
			cc.openSummary();
		}
	}

	public void click(Player p, Stage stage, CharacterCreation cc, InventoryClickEvent e) {
		if(stage == null) return;
		RPCharacter c = null;
		if(cc != null) {
			c = cc.getCharacter();
		} else {
			c = PlayerManager.get(p).getActiveCharacter();
		}
		if(c == null) return;
		Inventory inventory = e.getClickedInventory();
		if(inventory == null) return;
		if(!(inventory.getHolder() instanceof RPCHolder)) return;
		RPCHolder h = (RPCHolder) inventory.getHolder();
		SelectionStage s = (SelectionStage) stage;
		for(int i = 0; i<s.getSlots().size(); i++) {
			if(s.getSlots().get(i) == e.getSlot()) {
				SelectableItem item = s.getOptions().get(i);
				String error = toggleSelection(p, s, cc, item);
				if (error != null) {
					for (String line : error.split("\n")) RPTexts.send(p, line);
					p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
					return;
				}
				p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BIT, 1f, 1f);
				if (cc == null) {
					ProstheticTraitRules.stripReplacedInjuries(c);
					c.update();
					RPCharacters.getPlayerManager().savePlayer(p);
					RPCharacters.getPlayerManager().reevaluateFreeze(p);
				}
				InventoryManager inv = new InventoryManager();
				inv.selectionUpdate(e.getView().getTopInventory(), p, s, cc);
			}
		}
		if(e.getSlot() == s.getSize()-9) {
			if(cc != null) {
				if (cc.isEditingFromSummary()) {
					h.override();
					p.closeInventory();
					cc.returnToSummary();
					return;
				}
				if (cc.isEditing()) {
					h.override();
					p.closeInventory();
					cc.returnToSummary();
					return;
				}
				cc.cancel();
			}
			h.override();
			p.closeInventory();
			return;
		}
		if(e.getSlot() == s.getSize()-1) {
			h.override();
			s.confirm(p, cc);
		}
	}

	/** Shared selection rules for inventory menus and the creation wizard. */
	public static String toggleSelection(Player player, SelectionStage stage, CharacterCreation creation,
			SelectableItem item) {
		Denial denial = tryToggle(player, stage, creation, item);
		return denial == null ? null : denial.text();
	}

	public enum DenialKind { CONFLICT, FULL, TOO_EXPENSIVE, REQUIREMENTS, OTHER }

	/** Why a pick was refused; the wording can change in messages.yml, the kind cannot. */
	public record Denial(DenialKind kind, String text) {}

	/** {@link #toggleSelection} with the kind of refusal, or null when the pick was made. */
	public static Denial tryToggle(Player player, SelectionStage stage, CharacterCreation creation,
			SelectableItem item) {
		RPCharacter character = creation == null ? PlayerManager.get(player).getActiveCharacter() : creation.getCharacter();
		Set<String> traitIds = conflictTraitIds(character, stage, creation);
		boolean replace = !item.isSelected() && stage.getMaxSelections() == 1
				&& stage.getSelections() >= 1 && ("class".equalsIgnoreCase(item.getType())
						|| creation != null && creation.getWizard() != null);
		Set<String> nextIds = new LinkedHashSet<>(traitIds);
		if (replace) stage.getSelection().forEach(chosen -> nextIds.remove(chosen.getId()));
		if (!item.isSelected()) {
			for (SelectableItem stored : stage.getSelection()) {
				if (!replace && stored.isExclusive(item)) return new Denial(DenialKind.CONFLICT, Texts.errorText("creation.one-more-incompatible-traits"));
			}
			for (String traitId : nextIds) {
				Trait trait = TraitLoader.getByString(traitId);
				if (item.isExclusive(traitId) || trait != null && trait.getTraitData() != null
						&& trait.getTraitData().isExclusive(item.getId())) {
					return new Denial(DenialKind.CONFLICT, Texts.errorText("creation.one-more-incompatible-traits"));
				}
			}
			if (stage.getSelections() >= stage.getMaxSelections() && !replace) return new Denial(DenialKind.FULL, Texts.errorText("creation.cannot-make-any-more"));
			long available = stage.getPoints();
			if (replace) for (SelectableItem chosen : stage.getSelection()) available += chosen.getCost();
			if (item.getCost() > available) return new Denial(DenialKind.TOO_EXPENSIVE, Texts.errorText("creation.cannot-afford-trait"));
			if (item.hasDependency() && !dependencyMet(item.getDependency(), character, nextIds, creation, stage)) {
				return new Denial(DenialKind.REQUIREMENTS, Texts.errorText("creation.lacking-requirements"));
			}
			if ("trait".equalsIgnoreCase(item.getType())) {
				Trait trait = TraitLoader.getByString(item.getId());
				if (trait != null && !PlaytimeGate.canSelectTrait(player, trait)) return new Denial(DenialKind.OTHER, PlaytimeGate.denialMessage(player, trait));
			}
		} else {
			nextIds.remove(item.getId());
		}
		if (replace || item.isSelected()) {
			// A replacement must preserve dependencies just like removing a pick.
			Set<String> resultingIds = new LinkedHashSet<>(nextIds);
			if (replace) resultingIds.add(item.getId());
			for (String traitId : resultingIds) {
				Trait trait = TraitLoader.getByString(traitId);
				if (trait == null || trait.getTraitData() == null || !trait.getTraitData().hasDependency()) continue;
				Dependency dependency = trait.getTraitData().getDependency();
				if (dependency == null || dependency.getDependencies() == null) continue;
				boolean removed = replace ? stage.getSelection().stream().anyMatch(chosen -> dependency.getDependencies().contains(chosen.getId()))
						: dependency.getDependencies().contains(item.getId());
				if (removed && !(replace
						? dependencyMet(dependency, character, resultingIds, creation, stage)
						: dependencyStillMet(dependency, character, traitIds, item.getId(), creation, stage))) {
					String message = Texts.errorText("creation.trait-dependent-trait-remove", "trait", trait.getName());
					return new Denial(DenialKind.OTHER,
							creation != null && creation.getWizard() != null ? message : dependency.toString() + "\n" + message);
				}
			}
		}
		if (replace) {
			for (SelectableItem chosen : new ArrayList<>(stage.getSelection())) {
				stage.unSelect(chosen);
				chosen.setSelected(false);
				if (creation != null) creation.getTempData().mergeFromReverse(chosen.getAttributeData());
			}
		}
		if (item.isSelected()) stage.unSelect(item);
		else stage.select(item);
		if (creation != null) item.click(creation);
		else item.click(character);
		return null;
	}

	private static boolean usesDraftTraits(CharacterCreation cc, SelectionStage stage) {
		return cc != null && stage.getTarget() != null && stage.getTarget().equalsIgnoreCase("trait");
	}

	/**
	 * During a creation or edit session, this stage's picks are the draft.
	 * Saved traits of the same key are stale until confirm. Other keys stay live.
	 * Outside a session, clicks write the character immediately, so the saved list is current.
	 */
	private static Set<String> conflictTraitIds(RPCharacter character, SelectionStage stage, CharacterCreation cc) {
		Set<String> ids = new LinkedHashSet<>();
		boolean draft = usesDraftTraits(cc, stage);
		if (character.getTraits() != null) {
			for (Trait trait : character.getTraits()) {
				if (draft && sameStageKey(trait, stage.getKey())) {
					continue;
				}
				if (trait.getId() != null) {
					ids.add(trait.getId());
				}
			}
		}
		if (draft) {
			for (SelectableItem selected : stage.getSelection()) {
				if (selected.getId() != null) {
					ids.add(selected.getId());
				}
			}
		}
		return ids;
	}

	private static boolean sameStageKey(Trait trait, String stageKey) {
		if (stageKey == null || trait.getTraitData() == null || trait.getTraitData().getKey() == null) {
			return false;
		}
		return trait.getTraitData().getKey().equalsIgnoreCase(stageKey);
	}

	private static boolean dependencyMet(Dependency dependency, RPCharacter character, Set<String> traitIds,
			CharacterCreation cc, SelectionStage stage) {
		if (usesDraftTraits(cc, stage) && dependency.getType() != null && dependency.getType().equalsIgnoreCase("trait")) {
			return dependency.satisfiedBy(traitIds);
		}
		return dependency.check(character);
	}

	private static boolean dependencyStillMet(Dependency dependency, RPCharacter character, Set<String> traitIds,
			String removedId, CharacterCreation cc, SelectionStage stage) {
		if (usesDraftTraits(cc, stage) && dependency.getType() != null && dependency.getType().equalsIgnoreCase("trait")) {
			return dependency.satisfiedByExcluding(traitIds, removedId);
		}
		return dependency.checkExclude(character, removedId);
	}

	private void handleSummaryClick(Player p, InventoryClickEvent e) {
		if (!activeCreators.containsKey(p)) {
			return;
		}
		CharacterCreation cc = activeCreators.get(p);
		ItemStack clicked = e.getCurrentItem();
		if (clicked == null || clicked.getItemMeta() == null) {
			return;
		}
		NamespacedKey actionKey = new NamespacedKey(RPCharacters.plugin, SUMMARY_ACTION_KEY);
		String action = clicked.getItemMeta().getPersistentDataContainer().get(actionKey, PersistentDataType.STRING);
		if (action == null) {
			return;
		}
		if (e.getInventory().getHolder() instanceof RPCHolder holder) {
			holder.override();
		}
		p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BIT, 1f, 1f);
		if ("confirm".equals(action)) {
			if (cc.isPreview()) {
				cc.endPreview();
			} else if (cc.isEditing()) {
				cc.closeEditSession();
			} else {
				cc.finish();
			}
			return;
		}
		if ("cancel".equals(action)) {
			p.closeInventory();
			cc.cancel();
			return;
		}
		if ("clues".equals(action)) {
			if (cc.isPreview()) {
				Texts.error(p, "creation.preview-one-stage-only");
				return;
			}
			InventoryManager inv = new InventoryManager();
			CreationGuiContext context = cc.isEditing() ? CreationGuiContext.EDIT_SUMMARY : CreationGuiContext.CREATION_SUMMARY;
			inv.cluesView(p, cc.getCharacter(), context, cc);
			return;
		}
		if (action.startsWith("edit:")) {
			if (cc.isPreview()) {
				Texts.error(p, "creation.preview-one-stage-only");
				return;
			}
			String stageId = action.substring("edit:".length());
			Stage stage = StageLoader.getById(stageId);
			if (cc.isEditing() && isClassStage(stage)
					&& net.tfminecraft.rpcharacters.classpick.ClassUnlocks.isLockedIn(cc.getCharacter())) {
				Texts.error(p, "creation.class-bound-character-cant");
				return;
			}
			if (cc.isEditing() && isClassStage(stage) && ClassPickService.isEnabled()) {
				// Class picks are priced by the class picker, not the stage's lock and paid changes.
				cc.closeEditSession();
				ClassPickGui.open(p);
				return;
			}
			if (StageEditLock.isSealed(stage, cc.getCharacter())) {
				RPTexts.send(p, StageEditLock.sealedMessage());
				return;
			}
			if (stage != null && !StageEditLock.canEdit(p, stage, cc.getCharacter())
					&& !PaidChangeService.canPayToOpen(stage)) {
				Texts.error(p, "creation.choice-locked-no-longer");
				return;
			}
			cc.jumpToStageForEdit(stageId);
		}
	}

	public static boolean isClassStage(Stage stage) {
		return stage instanceof SelectionStage selection && "class".equalsIgnoreCase(selection.getTarget());
	}

	public void nonCreationClick(Player p, InventoryClickEvent e) {
		Inventory inv = e.getClickedInventory();
		if(!e.getClickedInventory().equals(e.getView().getTopInventory())) return;
		if(!(inv.getHolder() instanceof RPCHolder)) return;
		RPCHolder h = (RPCHolder) inv.getHolder();
		e.setCancelled(true);
		click(p, h.getStage(), null, e);
	}
	
	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	@EventHandler
	public void selectionClick(InventoryClickEvent e) {
		Player p = (Player) e.getWhoClicked();
		if(e.getClickedInventory() == null) return;
		if(!e.getClickedInventory().equals(e.getView().getTopInventory())) return;
		if (RPCHolder.menuOf(e.getView().getTopInventory()) == RPCHolder.Menu.CREATION_SUMMARY) {
			e.setCancelled(true);
			handleSummaryClick(p, e);
			return;
		}
		if(!activeCreators.containsKey(p)) {
			nonCreationClick(p, e);
			return;
		}
		e.setCancelled(true);
		if (RPCHolder.menuOf(e.getView().getTopInventory()) == RPCHolder.Menu.CLUES) {
			return;
		}
		CharacterCreation cc = activeCreators.get(p);
		Stage activeStage = cc.getActiveStage();
		if (activeStage instanceof SelectionStage) {
			click(p, activeStage, cc, e);
		} else if (activeStage instanceof AttributesStage) {
			attributesClick(p, (AttributesStage) activeStage, cc, e);
		}
	}

	private void attributesClick(Player p, AttributesStage s, CharacterCreation cc, InventoryClickEvent e) {
		Inventory inventory = e.getClickedInventory();
		if (!(inventory.getHolder() instanceof RPCHolder)) {
			return;
		}
		RPCHolder h = (RPCHolder) inventory.getHolder();
		int slot = e.getSlot();
		if (slot == s.getSize() - 9) {
			if (cc != null) {
				if (cc.isEditingFromSummary() || cc.isEditing()) {
					h.override();
					p.closeInventory();
					cc.returnToSummary();
					return;
				}
				cc.cancel();
			}
			h.override();
			p.closeInventory();
			return;
		}
		if (slot == s.getSize() - 1) {
			h.override();
			s.confirm(p, cc);
			return;
		}
		ItemStack clicked = e.getCurrentItem();
		if (clicked == null || clicked.getItemMeta() == null) {
			return;
		}
		NamespacedKey attrKey = new NamespacedKey(RPCharacters.plugin, "attr_id");
		NamespacedKey actionKey = new NamespacedKey(RPCharacters.plugin, "attr_action");
		String attr = clicked.getItemMeta().getPersistentDataContainer()
			.get(attrKey, PersistentDataType.STRING);
		String action = clicked.getItemMeta().getPersistentDataContainer()
			.get(actionKey, PersistentDataType.STRING);
		if (attr == null || action == null) {
			return;
		}
		boolean changed = false;
		if ("plus".equals(action)) {
			changed = s.tryIncrease(attr);
			if (!changed) {
				Texts.error(p, "creation.cannot-increase", "attr", attr);
				p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
				return;
			}
		} else if ("minus".equals(action)) {
			changed = s.tryDecrease(attr);
			if (!changed) {
				Texts.error(p, "creation.cannot-decrease", "attr", attr);
				p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
				return;
			}
		} else {
			return;
		}
		p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BIT, 1f, 1f);
		InventoryManager inv = new InventoryManager();
		inv.attributesUpdate(e.getView().getTopInventory(), p, s, cc);
	}
	
	@EventHandler
	public void stopClose(InventoryCloseEvent e) {
		Player p = (Player) e.getPlayer();
		if(!(e.getInventory().getHolder() instanceof RPCHolder)) return;
		RPCHolder h = (RPCHolder) e.getInventory().getHolder();
		if(!activeCreators.containsKey(p)) {
			if(h.isOverridden()) return;
			if(h.getStage() == null) return;
			Stage stage = h.getStage();
			if(stage instanceof SelectionStage) {
			new BukkitRunnable()
			{
				public void run()
				{
					if (!p.isOnline() || activeCreators.containsKey(p)) return;
					InventoryManager inv = new InventoryManager();
					inv.selectionView(p, (SelectionStage) stage, null);
				}
			}.runTaskLater(RPCharacters.plugin, 3L);
			} else if (stage instanceof AttributesStage) {
				new BukkitRunnable() {
					public void run() {
						if (!p.isOnline() || activeCreators.containsKey(p)) return;
						InventoryManager inv = new InventoryManager();
						inv.attributesView(p, (AttributesStage) stage, null);
					}
				}.runTaskLater(RPCharacters.plugin, 3L);
			}
			return;
		}
		CharacterCreation cc = activeCreators.get(p);
		if (cc.isPreview()) {
			if (h.isOverridden()) {
				return;
			}
			cc.endPreview();
			return;
		}
		if (h.getStage() instanceof SummaryStage) {
			Stage expectedStage = cc.getActiveStage();
			if (h.isOverridden()) {
				return;
			}
			new BukkitRunnable() {
				public void run() {
					if (canReopen(p, cc, expectedStage)) {
						cc.openSummary();
					}
				}
			}.runTaskLater(RPCharacters.plugin, 3L);
			return;
		}
		Stage activeStage = cc.getActiveStage();
		if(activeStage instanceof SelectionStage) {
			SelectionStage s = (SelectionStage) activeStage;
			if(!s.isActive()) return;
			if(h.isOverridden()) return;
			new BukkitRunnable()
			{
				public void run()
				{
					if (!canReopen(p, cc, s) || !s.isActive()) return;
					InventoryManager inv = new InventoryManager();
					inv.selectionView(p, s, cc);
				}
			}.runTaskLater(RPCharacters.plugin, 3L);
		} else if (activeStage instanceof AttributesStage) {
			AttributesStage s = (AttributesStage) activeStage;
			if (!s.isActive()) return;
			if (h.isOverridden()) return;
			new BukkitRunnable() {
				public void run() {
					if (!canReopen(p, cc, s) || !s.isActive()) return;
					InventoryManager inv = new InventoryManager();
					inv.attributesView(p, s, cc);
				}
			}.runTaskLater(RPCharacters.plugin, 3L);
		}
	}
	private static boolean canReopen(Player player, CharacterCreation creation, Stage stage) {
		if (!player.isOnline() || activeCreators.get(player) != creation
				|| creation.isCancelled() || creation.getActiveStage() != stage) {
			return false;
		}
		if (player.getOpenInventory() != null && player.getOpenInventory().getTopInventory() != null
				&& RPCHolder.menuOf(player.getOpenInventory().getTopInventory()) == RPCHolder.Menu.CLUES) {
			return false;
		}
		return true;
	}

}
