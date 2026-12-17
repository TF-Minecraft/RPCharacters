package net.tfminecraft.rpcharacters.grave;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import net.tfminecraft.rpcharacters.identity.DisplayIdentityService;
import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.body.CharacterBodies;
import net.tfminecraft.rpcharacters.utils.Texts;
import net.tfminecraft.tlibs.character.Characters;

public final class GraveHologramTexts {

	private GraveHologramTexts() {}

	public static List<String> baseLines(Grave grave) {
		List<String> lines = new ArrayList<>();
		if (grave == null) {
			return lines;
		}
		lines.add(ownerName(grave));
		if (GraveLoader.isHologramShowKiller()) {
			String killerLine = killerLine(grave);
			if (killerLine != null && !killerLine.isBlank()) {
				lines.add(killerLine);
			}
		}
		String timerLine = GraveTimerFormat.timerLine(grave);
		if (timerLine != null && !timerLine.isBlank()) {
			lines.add(timerLine);
		}
		return lines;
	}

	private static String ownerName(Grave grave) {
		UUID character = grave.getCharacterOwner();
		CharacterBodies bodies = RPCharacters.getCharacterBodies();
		if (character != null || bodies != null) {
			if (character == null && grave.getOwner() != null) character = bodies.migrationHeir(grave.getOwner());
			// The hologram is public, so it shows the alias, never a real name the character keeps private.
			return character == null ? offlineName(grave.getOwner()) : Characters.info(character)
					.filter(info -> info.ref().ownerId().equals(grave.getOwner()))
					.map(info -> publicName(info.ref().characterId()).orElse(info.name()))
					.filter(name -> !name.isBlank())
					.orElseGet(() -> offlineName(grave.getOwner()));
		}
		Player owner = grave.getOwner() != null ? Bukkit.getPlayer(grave.getOwner()) : null;
		return owner != null ? characterOrName(owner) : offlineName(grave.getOwner());
	}

	private static String killerLine(Grave grave) {
		String stored = grave.getKillerDisplay();
		if (stored != null && !stored.isBlank()) {
			return stored.startsWith(GraveKillerDisplay.PREFIX)
					? Texts.line("grave.killed-by", "killer", stored.substring(GraveKillerDisplay.PREFIX.length()))
					: stored;
		}
		if (grave.getKiller() != null) {
			return Texts.line("grave.killed-by", "killer", offlineName(grave.getKiller()));
		}
		return null;
	}

	public static List<String> linesForViewer(Player viewer, Grave grave) {
		List<String> lines = new ArrayList<>(baseLines(grave));
		if (showsLootHint(viewer, grave)) {
			lines.add(Texts.successText("grave.rob-hint"));
		}
		return lines;
	}

	private static boolean showsLootHint(Player viewer, Grave grave) {
		if (viewer == null || grave == null || grave.isOwner(viewer.getUniqueId())) {
			return false;
		}
		return GraveLootRules.canSteal(viewer, grave) || !grave.isLocked();
	}

	/** Asks this plugin's own identity service, so an older TLibs on the server cannot break graves. */
	private static java.util.Optional<String> publicName(UUID characterId) {
		var identity = RPCharacters.getCharacterIdentity();
		return identity == null ? java.util.Optional.empty() : identity.publicName(characterId);
	}

	private static String characterOrName(Player player) {
		String character = DisplayIdentityService.resolveCharacterName(player);
		if (character != null && !character.isBlank()) {
			return character;
		}
		return player.getName() != null ? player.getName() : Texts.plain("grave.unknown");
	}

	private static String offlineName(java.util.UUID id) {
		if (id == null) {
			return Texts.plain("grave.unknown");
		}
		String name = Bukkit.getOfflinePlayer(id).getName();
		return name != null && !name.isBlank() ? name : Texts.plain("grave.unknown");
	}
}
