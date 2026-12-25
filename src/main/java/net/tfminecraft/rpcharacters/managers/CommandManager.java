package net.tfminecraft.rpcharacters.managers;

import java.util.Locale;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import net.Indyuce.mmocore.MMOCore;
import net.Indyuce.mmocore.api.player.profess.PlayerClass;
import net.tfminecraft.rpcharacters.Cache;
import net.tfminecraft.rpcharacters.classpick.ClassPickGui;
import net.tfminecraft.rpcharacters.classpick.ClassPickAdminCommand;
import net.tfminecraft.rpcharacters.classpick.ClassPickReset;
import net.tfminecraft.rpcharacters.classpick.ClassUnlockCommand;
import net.tfminecraft.rpcharacters.loaders.ChatLoader;
import net.tfminecraft.rpcharacters.loaders.TraitLoader;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.objects.trait.Trait;
import net.tfminecraft.rpcharacters.Permissions;
import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.mmocore.ClassService;
import net.tfminecraft.rpcharacters.utils.ClueGiver;
import net.tfminecraft.rpcharacters.utils.ClueProgressFormatter;
import net.tfminecraft.rpcharacters.utils.RPTexts;
import net.tfminecraft.rpcharacters.utils.Texts;
import net.tfminecraft.rpcharacters.utils.TraitChangeService;
import net.tfminecraft.rpcharacters.loaders.PermadeathZoneLoader;
import net.tfminecraft.rpcharacters.clues.discovery.ClueAdminModeService;
import net.tfminecraft.rpcharacters.permadeath.PermadeathAdminCommands;
import net.tfminecraft.rpcharacters.clues.discovery.ClueDiscoveryVisualManager;
import net.tfminecraft.rpcharacters.creation.CreationStageHelp;
import net.tfminecraft.rpcharacters.command.CharCommand;
import net.tfminecraft.rpcharacters.enums.Status;
import net.tfminecraft.rpcharacters.injuries.RpInjureService;
import net.tfminecraft.rpcharacters.identity.TempAliasService;
import net.tfminecraft.rpcharacters.playerlist.HiddenCharacterAdminCommand;
import net.tfminecraft.rpcharacters.playerlist.HiddenCharacterListing;
import net.tfminecraft.rpcharacters.persona.CharacterSlotService;
import net.tfminecraft.rpcharacters.evilrp.EvilRpCommands;
import net.tfminecraft.rpcharacters.prison.PrisonSwitch;
import net.tfminecraft.rpcharacters.pvp.StrikeChoice;
import net.tfminecraft.rpcharacters.party.PartyCommand;
import net.tfminecraft.rpcharacters.tutorial.TutorialCommands;
import net.tfminecraft.rpcharacters.tutorial.TutorialService;
import net.tfminecraft.rpcharacters.wardrobe.WardrobeCommand;

public class CommandManager implements Listener, CommandExecutor{
	public String cmd1 = "rpcharacter";
	
	@Override
	public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {

		if (!cmd.getName().equalsIgnoreCase(cmd1)) {
			return true;
		}
		if (sender instanceof Player player && args.length == 1) {
			var creation = CreationManager.activeCreators.get(player);
			if (creation != null && creation.getWizard() != null
					&& java.util.Set.of("menu", "create", "next", "back", "help", "cancel").contains(args[0].toLowerCase(java.util.Locale.ROOT))
					&& !(args[0].equalsIgnoreCase("back") && ClueInputManager.isPending(player))) {
				creation.getWizard().resume();
				return true;
			}
		}
		// Staff keep the chest view for another player's characters with /rpcharacter menu <player>.
		if (args.length >= 1 && args[0].equalsIgnoreCase("menu") && (args.length == 1 || !Permissions.isAdmin(sender))
				&& sender instanceof Player player && RPCharacters.getCharacterBodies() != null) {
			RPCharacters.getCharacterBodies().requestSelection(player);
			return true;
		}
		if (args.length >= 1 && CharCommand.isPersonaSubcommand(args[0])) {
			return CharCommand.handle(sender, label, args);
		}
		if (args.length >= 1 && args[0].equalsIgnoreCase(WardrobeCommand.SUBCOMMAND)) {
			return WardrobeCommand.handle(sender, label, args);
		}
		if (args.length >= 1 && args[0].equalsIgnoreCase(PartyCommand.SUBCOMMAND)) {
			return PartyCommand.handle(sender, args);
		}
		if (args.length >= 2 && args[0].equalsIgnoreCase("admin")
				&& args[1].equalsIgnoreCase(ClassPickReset.SUBCOMMAND)) {
			return ClassPickReset.handle(sender, args, 2);
		}
		if (args.length >= 2 && args[0].equalsIgnoreCase("admin")
				&& args[1].equalsIgnoreCase(ClassPickAdminCommand.SUBCOMMAND)) {
			return ClassPickAdminCommand.handle(sender, args, 2);
		}
		if (args.length >= 2 && args[0].equalsIgnoreCase("admin")
				&& args[1].equalsIgnoreCase(net.tfminecraft.rpcharacters.body.BodyAdminCommand.SUBCOMMAND)) {
			return net.tfminecraft.rpcharacters.body.BodyAdminCommand.handle(sender, args, 2);
		}
		if (args.length >= 2 && args[0].equalsIgnoreCase("admin")
				&& args[1].equalsIgnoreCase(PrisonSwitch.SUBCOMMAND)) {
			return PrisonSwitch.handle(sender, args, 2);
		}
		if (args.length >= 2 && args[0].equalsIgnoreCase("admin")
				&& args[1].equalsIgnoreCase(HiddenCharacterAdminCommand.SUBCOMMAND)) {
			return HiddenCharacterAdminCommand.handle(sender, args, 2);
		}
		if (args.length >= 1 && args[0].equalsIgnoreCase("admin")) {
			return handleAdmin(sender, args);
		}
		if (args.length >= 1 && args[0].equalsIgnoreCase("permakill")) {
			if (!Permissions.isAdmin(sender)) {
				Texts.noPermission(sender);
				return true;
			}
			return PermadeathAdminCommands.handlePermakill(sender, args, 1, "permakill");
		}
		if (args.length > 2 && args[0].equalsIgnoreCase("injure") && Permissions.isAdmin(sender)) {
			return PermadeathAdminCommands.handleInjure(sender, args, 1,
					"/rpcharacter admin injure <player> [character] [permanent]");
		}
		if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
			if (!Permissions.isAdmin(sender)) {
				Texts.noPermission(sender);
				return true;
			}
			RPCharacters.plugin.reloadConfigs(sender);
			return true;
		}
		if (args.length >= 1 && args[0].equalsIgnoreCase("catalog")) {
			if (!Permissions.isAdmin(sender)) {
				Texts.noPermission(sender);
				return true;
			}
			if (args.length == 1 || !args[1].equalsIgnoreCase("sync")) {
				Texts.usage(sender, "command.usage-rpcharacter-catalog-sync");
				return true;
			}
			Texts.staff(sender, "command.syncing-creation-catalog");
			// Build on main thread (editable_kit ItemStack preview), then PUT async.
			Bukkit.getScheduler().runTask(RPCharacters.plugin, () -> {
				String json = net.tfminecraft.rpcharacters.catalog.CreationCatalogSyncService
					.buildPayloadJson();
				Bukkit.getScheduler().runTaskAsynchronously(RPCharacters.plugin, () -> {
					var result = net.tfminecraft.rpcharacters.catalog.CreationCatalogSyncService
						.pushJson(json);
					Bukkit.getScheduler().runTask(RPCharacters.plugin, () -> {
						if (result.ok) {
							Texts.staff(sender, "command.creation-catalog-synced-stages", "stages", result.stages, "races", result.races, "traits", result.traits, "classes", result.classes);
						} else {
							Texts.error(sender, "command.catalog-sync-failed", "error", result.error != null ? result.error : "unknown");
						}
					});
				});
			});
			return true;
		}
		if (args.length >= 1 && args[0].equalsIgnoreCase("pending")) {
			if (!Permissions.isAdmin(sender)) {
				Texts.noPermission(sender);
				return true;
			}
			if (args.length == 1 || !args[1].equalsIgnoreCase("sync")) {
				Texts.usage(sender, "command.usage-rpcharacter-pending-sync");
				return true;
			}
			Texts.staff(sender, "command.pulling-pending-web-character");
			net.tfminecraft.rpcharacters.ingest.CharacterIngestService.forcePullAsync(RPCharacters.plugin);
			Texts.staff(sender, "command.pending-sync-started-see");
			return true;
		}
		if (args.length >= 1 && args[0].equalsIgnoreCase("wipe")) {
			return net.tfminecraft.rpcharacters.wipe.WipeCommand.handle(sender, args);
		}
		if (args.length >= 1 && args[0].equalsIgnoreCase("reclaimkit")) {
			if (!Permissions.isAdmin(sender)) {
				Texts.noPermission(sender);
				return true;
			}
			if (args.length < 4) {
				Texts.usage(sender, "command.usage-rpcharacter-reclaimkit-player");
				return true;
			}
			Player target = Bukkit.getPlayerExact(args[1]);
			if (target == null || !target.isOnline()) {
				Texts.error(sender, "command.player-must-online", "input", args[1]);
				return true;
			}
			net.tfminecraft.rpcharacters.kit.KitService.ResetResult result =
					net.tfminecraft.rpcharacters.kit.KitService.reclaimKit(
							target, args[2], args[3]
					);
			if (!result.ok) {
				Texts.error(sender, "common.staff-error", "text", result.message);
				return true;
			}
			Texts.staff(sender, "common.staff-done", "text", result.message);
			return true;
		}
		if (args.length >= 1 && args[0].equalsIgnoreCase("resetkit")) {
			if (!Permissions.isAdmin(sender)) {
				Texts.noPermission(sender);
				return true;
			}
			if (args.length < 4) {
				Texts.usage(sender, "command.usage-rpcharacter-resetkit-player");
				return true;
			}
			Player target = Bukkit.getPlayerExact(args[1]);
			if (target == null || !target.isOnline()) {
				Texts.error(sender, "command.player-must-online", "input", args[1]);
				return true;
			}
			net.tfminecraft.rpcharacters.kit.KitService.ResetResult result =
					net.tfminecraft.rpcharacters.kit.KitService.resetKit(
							target, args[2], args[3]
					);
			if (!result.ok) {
				Texts.error(sender, "common.staff-error", "text", result.message);
				return true;
			}
			Texts.staff(sender, "common.staff-done", "text", result.message);
			if (!result.psWipeOk) {
				Texts.warning(sender, "kit.site-wipe-failed", "error", result.psWipeError != null ? result.psWipeError : "unknown");
			}
			return true;
		}
		if (!(sender instanceof Player)) {
			Texts.playersOnly(sender);
			return true;
		}

		Player p = (Player) sender;
		if(args.length == 0) return true;
			if(cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("kit")) {
				if (args.length < 2 || args[1] == null || args[1].isBlank()) {
					Texts.usage(p, "command.usage-rpcharacter-kit-id");
					return true;
				}
				net.tfminecraft.rpcharacters.kit.KitService.tryClaim(p, args[1]);
				return true;
			} else if(cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("create") && args.length == 1) {
				Texts.info(p, "command.new-character-character-menu");
				return true;
			} else if(cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("next") && args.length == 1) {
				if(!CreationManager.activeCreators.containsKey(p)) {
					Texts.error(p, "command.dont-active-creator");
					return true;
				}
				if(!CreationManager.activeCreators.get(p).canNext()) {
					Texts.error(p, "command.cant-rpcharacter-next-stage");
					return true;
				}
				CreationManager.next(p);
				return true;
			} else if(cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("back") && args.length == 1) {
				if(!CreationManager.activeCreators.containsKey(p) && !ClueInputManager.isPending(p)) {
					Texts.error(p, "command.dont-active-creator");
					return true;
				}
				CreationManager.back(p);
				return true;
			} else if(cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("help") && args.length == 1) {
				if(!CreationManager.activeCreators.containsKey(p)) {
					Texts.error(p, "command.dont-active-creator");
					return true;
				}
				CreationStageHelp.send(p, CreationManager.activeCreators.get(p));
				return true;
			} else if(cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("menu") && args.length >= 1) {
				Player target = p;
				if(args.length > 1) {
					Player argPlayer = Bukkit.getPlayerExact(args[1]);
					if(argPlayer != null && !Permissions.isAdmin(sender)) {
						Texts.error(p, "command.not-access-view-other");
						return true;
					} else if(argPlayer != null) {
						target = argPlayer;
					}
				}
				if(CreationManager.activeCreators.containsKey(p)) {
					Texts.error(p, "command.busy-creating-character");
					return true;
				}
				InventoryManager inv = new InventoryManager();
				inv.profileView(p, target);
				return true;
			} else if(cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("cancel") && args.length == 1) {
				if(!CreationManager.activeCreators.containsKey(p)) {
					Texts.error(p, "command.dont-active-creator");
					return true;
				}
				CreationManager.activeCreators.get(p).cancel();
				return true;
			} else if(cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("edit") && args.length == 1) {
				if(CreationManager.activeCreators.containsKey(p) && !CreationManager.activeCreators.get(p).isEditing()) {
					if (CreationManager.activeCreators.get(p).isPreview()) {
						Texts.error(p, "command.busy-previewing-stage");
					} else {
						Texts.error(p, "command.busy-creating-character");
					}
					return true;
				}
				CreationManager.initiateEdit(p);
				return true;
			} else if(cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("edit") && args.length == 2) {
				if(CreationManager.activeCreators.containsKey(p) && !CreationManager.activeCreators.get(p).isEditing()) {
					if (CreationManager.activeCreators.get(p).isPreview()) {
						Texts.error(p, "command.busy-previewing-stage");
					} else {
						Texts.error(p, "command.busy-creating-character");
					}
					return true;
				}
				CreationManager.initiateEditEntry(p, args[1]);
				return true;
			} else if (cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("stage")
					&& args.length >= 2 && args[1].equalsIgnoreCase("preview")) {
				if (!Permissions.isAdmin(sender)) {
					Texts.noPermission(p);
					return true;
				}
				if (args.length != 3) {
					Texts.usage(p, "command.usage-rpcharacter-stage-preview");
					return true;
				}
				CreationManager.initiateStagePreview(p, args[2]);
				return true;
			} else if(cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("setclass") && args.length == 3) {
				Player argPlayer = Bukkit.getPlayerExact(args[1]);
				if(!Permissions.isAdmin(sender)) {
					Texts.noPermission(p);
					return true;
				}
				if (argPlayer == null) {
                    Texts.error(p, "command.no-player-found");
                    return true;
                }
                String newClass = args[2].toUpperCase(Locale.ROOT);
				PlayerClass mmoClass = MMOCore.plugin.classManager.get(newClass);
				if(mmoClass == null) {
					Texts.error(p, "command.no-class-id", "new_class", newClass);
					return true;
				}
				if(argPlayer != null && CreationManager.activeCreators.containsKey(argPlayer)) {
					CreationManager.activeCreators.get(argPlayer).getCharacter().setMMOClass(newClass);
					Texts.info(argPlayer, "command.draft-class-set-applies", "class", mmoClass.getName());
					if(sender != argPlayer) {
						Texts.staff(p, "command.draft-class-set", "player", argPlayer.getName(), "class", mmoClass.getName());
					}
					return true;
				}
				PlayerData pd = PlayerManager.get(argPlayer);
				if(pd == null || !pd.hasActiveCharacter()) {
					Texts.error(p, "command.no-character", "player", argPlayer.getName());
					return true;
				}
				RPCharacter activeCharacter = pd.getActiveCharacter();
				String oldClassId = activeCharacter.getMMOClass();
				activeCharacter.setMMOClass(newClass);
				net.tfminecraft.rpcharacters.lifecycle.CharacterLifecycle.notifyClassChange(
						argPlayer, pd.getUniqueId(), activeCharacter, oldClassId, activeCharacter.getMMOClass());
				boolean alreadyOnClass = ClassService.isOnClass(argPlayer, newClass);
				ClassService.applyClass(argPlayer, newClass);
				if (!alreadyOnClass) {
					Texts.info(argPlayer, "command.class-changed", "class", mmoClass.getName());
				}
				return true;
			} else if(cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("seteighteen") && args.length == 3) {
				Player argPlayer = Bukkit.getPlayerExact(args[1]);
				if(!Permissions.isAdmin(sender)) {
					Texts.noPermission(p);
					return true;
				}
				if(argPlayer == null) {
					Texts.error(p, "command.no-player-found");
					return true;
				}
				if (!args[2].equalsIgnoreCase("true") && !args[2].equalsIgnoreCase("false")) {
                    Texts.error(p, "command.value-must-true-false");
                    return true;
                }
                Boolean value = Boolean.parseBoolean(args[2]);
				PlayerData pd = PlayerManager.get(argPlayer);
				if (pd == null) {
					Texts.error(p, "command.player-data-not-loaded");
					return true;
				}
				pd.setEighteen(value);
				Texts.staff(p, "command.adult-set-staff", "player", argPlayer.getName(), "value", value.toString());
				Texts.info(argPlayer, "command.adult-set", "value", value.toString());
				return true;
			} else if(cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("skipcooldown") && args.length == 2) {
				Player argPlayer = Bukkit.getPlayerExact(args[1]);
				if(!Permissions.isAdmin(sender)) {
					Texts.noPermission(p);
					return true;
				}
				if(argPlayer == null) {
					Texts.error(p, "command.no-player-found");
					return true;
				}
				PlayerData pd = PlayerManager.get(argPlayer);
				if (pd == null) {
					Texts.error(p, "command.player-data-not-loaded");
					return true;
				}
				pd.clearCharacterSwitchCooldown();
				Texts.staff(p, "command.removed-cooldown", "player", argPlayer);
				Texts.info(argPlayer, "command.character-switch-cooldown-skipped");
				return true;
			} else if(cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("adminmode") && args.length == 2) {
				if(!Permissions.isAdmin(sender)) {
					Texts.noPermission(p);
					return true;
				}
				boolean enable;
				if (args[1].equalsIgnoreCase("on")) {
					enable = true;
				} else if (args[1].equalsIgnoreCase("off")) {
					enable = false;
				} else {
					Texts.usage(p, "command.usage-rpcharacter-adminmode-off");
					return true;
				}
				ClueAdminModeService.setEnabled(p, enable);
				if (enable) {
					Texts.staff(p, "command.clue-admin-mode-enabled");
				} else {
					Texts.staff(p, "command.clue-admin-mode-disabled");
					ClueDiscoveryVisualManager.get().clearViewer(p.getUniqueId());
				}
				ClueDiscoveryVisualManager.get().refreshViewer(p);
				return true;
			} else if (cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("discordgate")
					&& args.length == 3) {
				if (!Permissions.isAdmin(sender)) {
					Texts.noPermission(p);
					return true;
				}
				boolean enable;
				if (args[2].equalsIgnoreCase("on")) {
					enable = true;
				} else if (args[2].equalsIgnoreCase("off")) {
					enable = false;
				} else {
					Texts.usage(p, "command.usage-rpcharacter-discordgate-player");
					return true;
				}
				Player argPlayer = Bukkit.getPlayerExact(args[1]);
				if (argPlayer == null) {
					Texts.error(p, "command.no-online-player-found", "input", args[1]);
					return true;
				}
				RPCharacters.getPlayerManager().setDiscordGate(argPlayer, enable);
				if (enable) {
					Texts.staff(p, "command.discord-gate-survival-freeze", "player", argPlayer.getName());
				} else {
					Texts.staff(p, "command.discord-gate-off", "player", argPlayer.getName());
				}
				return true;
			} else if (cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("dismisspdwarning")) {
				// Old [Got It] buttons still in players' chat history run this.
				return TutorialCommands.dismiss(p, TutorialService.PERMADEATH_ZONE);
			} else if (cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("tutorial")) {
				return TutorialCommands.handle(p, args);
			} else if (cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("subclass") && args.length == 1) {
				ClassPickGui.openSubclasses(p);
				return true;
			} else if (cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("class") && args.length == 1) {
				ClassPickGui.open(p);
				return true;
			} else if (cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("strikes") && args.length == 1) {
				return EvilRpCommands.handleOwnStrikes(p);
			} else if (cmd.getName().equalsIgnoreCase(cmd1) && StrikeChoice.fromCommand(args[0]) != null) {
				return EvilRpCommands.handleDecision(p, args, StrikeChoice.fromCommand(args[0]));
			} else if (cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("setworldspawn")) {
				if (!Permissions.isAdmin(sender)) {
					Texts.noPermission(p);
					return true;
				}
				PermadeathZoneLoader.saveWorldSpawn(p.getLocation());
				Texts.staff(p, "command.permadeath-world-spawn-set");
				return true;
			} else if (cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("injure")) {
				if (!p.hasPermission("rpchar.injure")) {
					Texts.error(p, "command.cannot-injure-anyone-right");
					return true;
				}
				if (args.length != 2) {
					Texts.usage(p, "command.usage-rpcharacter-injure-player");
					if (Permissions.isAdmin(sender)) {
						Texts.usage(p, "command.staff-force-injure-rpcharacter");
					}
					return true;
				}
				Player target = Bukkit.getPlayerExact(args[1]);
				if (target == null || !target.isOnline()) {
					Texts.error(p, "command.no-player-found");
					return true;
				}
				RpInjureService.begin(p, target);
				return true;
			} else if(cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("addtrait") && args.length == 3) {
				if(!Permissions.isAdmin(sender)) {
					Texts.noPermission(p);
					return true;
				}
				Player argPlayer = Bukkit.getPlayerExact(args[1]);
				if(argPlayer == null) {
					Texts.error(p, "command.no-player-found");
					return true;
				}
				PlayerData pd = PlayerManager.get(argPlayer);
				if(pd == null || !pd.hasActiveCharacter()) {
					Texts.error(p, "command.no-active-character", "player", argPlayer.getName());
					return true;
				}
				Trait trait = TraitLoader.getByString(args[2]);
				if(trait == null) {
					Texts.error(p, "command.no-trait-found-id", "input", args[2]);
					return true;
				}

				RPCharacter character = pd.getActiveCharacter();
				for(Trait current : character.getTraits()) {
					if(current.getId().equalsIgnoreCase(trait.getId())) {
						Texts.error(p, "command.already-trait", "player", argPlayer.getName(), "id", trait.getId());
						return true;
					}
				}
				TraitChangeService.addTrait(argPlayer, character, trait);
				Texts.staff(p, "command.added-trait", "id", trait.getId(), "player", argPlayer.getName());
				TraitChangeService.sendGainedMessage(argPlayer, trait);
				return true;
			} else if(cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("removetrait") && args.length == 3) {
				if(!Permissions.isAdmin(sender)) {
					Texts.noPermission(p);
					return true;
				}
				Player argPlayer = Bukkit.getPlayerExact(args[1]);
				if(argPlayer == null) {
					Texts.error(p, "command.no-player-found");
					return true;
				}
				PlayerData pd = PlayerManager.get(argPlayer);
				if(pd == null || !pd.hasActiveCharacter()) {
					Texts.error(p, "command.no-active-character", "player", argPlayer.getName());
					return true;
				}

				RPCharacter character = pd.getActiveCharacter();
				Trait trait = null;
				for(Trait current : character.getTraits()) {
					if(current.getId().equalsIgnoreCase(args[2])) {
						trait = current;
						break;
					}
				}
				if(trait == null && character.removeMissingTrait(args[2])) {
					RPCharacters.getPlayerManager().savePlayer(argPlayer);
					Texts.staff(p, "command.removed-trait", "id", args[2], "player", argPlayer.getName());
					return true;
				}
				if(trait == null) {
					Texts.error(p, "command.does-not-trait", "player", argPlayer.getName(), "input", args[2]);
					return true;
				}

				TraitChangeService.removeTrait(argPlayer, character, trait);
				Texts.staff(p, "command.removed-trait", "id", trait.getId(), "player", argPlayer.getName());
				TraitChangeService.sendLostMessage(argPlayer, trait);
				return true;
			} else if(cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("clues")) {
				if (args.length == 1) {
					if (CreationManager.activeCreators.containsKey(p)) {
						Texts.error(p, "command.busy-creating-character");
						return true;
					}
					PlayerData pd = PlayerManager.get(p);
					if (pd == null || !pd.hasActiveCharacter()) {
						Texts.error(p, "command.no-active-character-2");
						return true;
					}
					InventoryManager inv = new InventoryManager();
					inv.cluesView(p, pd.getActiveCharacter());
					return true;
				}
				if (args.length == 2) {
					if (!Permissions.isAdmin(sender)) {
						Texts.noPermission(p);
						return true;
					}
					Player target = Bukkit.getPlayerExact(args[1]);
					if (target == null) {
						Texts.error(p, "command.no-player-found");
						return true;
					}
					PlayerData pd = PlayerManager.get(target);
					if (pd == null || !pd.hasActiveCharacter()) {
						Texts.error(p, "command.no-active-character", "player", target.getName());
						return true;
					}
					RPCharacter character = pd.getActiveCharacter();
					Texts.staff(p, "command.clues", "character", character.getName(), "player", target.getName());
					Texts.staff(p, "command.progress", "progress", ClueProgressFormatter.progressLine(character));
					int i = 1;
					for (String clue : character.getPlayerClues()) {
						Texts.staff(p, "command.clue-line", "number", i, "clue", clue);
						i++;
					}
					if (!ClueGiver.getAutomaticClues(character).isEmpty()) {
						Texts.staff(p, "command.automatic-race-clue-included");
					}
					return true;
				}
				Texts.error(p, "command.error-command-format");
				return true;
			} else if (cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("placeclue")) {
				if (!Permissions.canPlaceClues(sender)) {
					Texts.noPermission(p);
					return true;
				}
				if (args.length < 2) {
					Texts.usage(p, "command.usage-rpcharacter-placeclue-text");
					return true;
				}
				String text = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)).trim();
				if (text.isEmpty()) {
					Texts.error(p, "command.clue-text-cannot-empty");
					return true;
				}
				if (CreationManager.activeCreators.containsKey(p)) {
					Texts.error(p, "command.busy-creating-character");
					return true;
				}
				PlayerData placer = PlayerManager.get(p);
				if (placer == null || !placer.hasActiveCharacter()) {
					Texts.error(p, "command.no-active-character-2");
					return true;
				}
				RPCharacters.getPlaceClueManager().startAwaiting(p, text);
				return true;
			} else if (cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("removeclue")) {
				if (!Permissions.canPlaceClues(sender)) {
					Texts.noPermission(p);
					return true;
				}
				if (args.length != 1) {
					Texts.usage(p, "command.usage-rpcharacter-removeclue");
					return true;
				}
				int removed = SpawnedClueManager.get().clearPlacedByOwnerNear(p.getLocation(),
						PlaceClueManager.REMOVE_RADIUS, p.getUniqueId());
				if (removed == 0) {
					Texts.staff(p, "command.no-placed-clues-within", "radius", (int) PlaceClueManager.REMOVE_RADIUS);
					return true;
				}
				net.tfminecraft.rpcharacters.database.Database.log(p, "Removed " + removed + " placed clue(s) near "
						+ p.getWorld().getName() + " " + p.getLocation().getBlockX() + ","
						+ p.getLocation().getBlockY() + "," + p.getLocation().getBlockZ());
				Texts.staff(p, "command.removed-placed-clue-s", "removed", removed);
				return true;
			} else if (cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("clearclues")) {
				if (!Permissions.isAdmin(sender)) {
					Texts.noPermission(p);
					return true;
				}
				if (args.length < 2) {
					Texts.usage(p, "command.usage-rpcharacter-clearclues-radius");
					return true;
				}
				double radius;
				try {
					radius = Double.parseDouble(args[1]);
				} catch (NumberFormatException ex) {
					Texts.error(p, "command.radius-must-number");
					return true;
				}
				if (!Double.isFinite(radius) || radius <= 0) {
					Texts.error(p, "command.radius-must-greater-than");
					return true;
				}
				int removed = SpawnedClueManager.get().clearInRadius(p.getLocation(), radius);
				Texts.staff(p, "command.removed-spawned-clue-s", "removed", removed, "radius", radius);
				return true;
			} else if (cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("tempalias")) {
				if (!p.hasPermission(Cache.personaTempaliasPermission)) {
					Texts.noPermission(p);
					return true;
				}
				if (args.length < 2) {
					Texts.usage(p, "command.usage-rpcharacter-tempalias-name");
					return true;
				}
				String input = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)).trim();
				if (input.equalsIgnoreCase("clear")) {
					TempAliasService.clear(p);
					Texts.info(p, "command.cleared-session-temp-alias");
					return true;
				}
				String error = TempAliasService.set(p, input);
				if (error != null) {
					RPTexts.send(p, error);
					return true;
				}
				Texts.info(p, "command.session-temp-alias-set", "name", TempAliasService.getPlain(p));
				return true;
			} else if (cmd.getName().equalsIgnoreCase(cmd1) && args[0].equalsIgnoreCase("sethidden")) {
				if (!p.hasPermission(Cache.personaCharacterHiddenPermission)) {
					Texts.noPermission(p);
					return true;
				}
				PlayerData pd = PlayerManager.get(p);
				if (pd == null) {
					Texts.error(p, "command.player-data-not-loaded");
					return true;
				}
				// Without a slug, the character being played now.
				RPCharacter character = args.length < 2 ? pd.getActiveCharacter() : pd.getCharacterBySlug(args[1]);
				if (character == null) {
					if (args.length < 2) {
						Texts.usage(p, "command.sethidden-usage");
					} else {
						Texts.error(p, "command.no-character-id", "id", args[1]);
					}
					return true;
				}
				boolean forceClear = args.length >= 3 && args[2].equalsIgnoreCase("clear");
				character.setHidden(!forceClear && !character.isHidden());
				RPCharacters.getPlayerManager().savePlayer(p);
				HiddenCharacterListing.refresh(p);
				if (character.isHidden()) {
					Texts.info(p, "command.character-now-hidden-while", "character", character.getSlug());
				} else {
					Texts.info(p, "command.character-no-longer-hidden", "character", character.getSlug());
				}
				return true;
			}
		Texts.error(p, "command.error-command-format");
		return true;
	}

	private static boolean handleAdmin(CommandSender sender, String[] args) {
		if (!Permissions.isAdmin(sender)) {
			Texts.noPermission(sender);
			return true;
		}
		if (args.length < 2) {
			Texts.usage(sender, "command.usage-rpcharacter-admin-injure");
			return true;
		}
		if (args[1].equalsIgnoreCase("injure")) {
			return PermadeathAdminCommands.handleInjure(sender, args, 2,
					"/rpcharacter admin injure <player> [character] [permanent]");
		}
		if (args[1].equalsIgnoreCase("permakill")) {
			return PermadeathAdminCommands.handlePermakill(sender, args, 2, "permakill");
		}
		if (args[1].equalsIgnoreCase("strikes")) {
			return EvilRpCommands.handleAdmin(sender, args, 2);
		}
		if (args[1].equalsIgnoreCase("tutorial")) {
			return TutorialCommands.handleAdmin(sender, args, 2);
		}
		if (args[1].equalsIgnoreCase(net.tfminecraft.rpcharacters.mmocore.CarriedExperience.SUBCOMMAND)) {
			return net.tfminecraft.rpcharacters.mmocore.CarriedExperience.handle(sender, args, 2);
		}
		if (ClassUnlockCommand.isSubcommand(args[1])) {
			return ClassUnlockCommand.handle(sender, args, 2);
		}
		Texts.usage(sender, "command.usage-rpcharacter-admin-injure");
		return true;
	}

	@EventHandler
    public void onCommand(PlayerCommandPreprocessEvent event) {
		Player p = event.getPlayer();
		if(Permissions.isAdmin(p)) return;
		PlayerData pd = PlayerManager.get(p);
		if((pd != null && pd.hasActiveCharacter()) || !Cache.requireCharacter || !p.getGameMode().equals(GameMode.SURVIVAL)) return;
        String raw = event.getMessage().stripLeading();
        if (raw.startsWith("/")) {
            String withoutSlash = raw.substring(1);
            int space = withoutSlash.indexOf(' ');
            String label = (space < 0 ? withoutSlash : withoutSlash.substring(0, space)).toLowerCase(Locale.ROOT);
            if (label.equals("rpcharacter") || label.equals("roll") || ChatLoader.getChannelCommands().contains(label)) {
                return;
            }
        }

        event.setCancelled(true);
        Texts.error(event.getPlayer(), "command.cannot-other-commands-when");
    }
}
