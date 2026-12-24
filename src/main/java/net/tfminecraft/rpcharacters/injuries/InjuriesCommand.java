package net.tfminecraft.rpcharacters.injuries;

import java.util.List;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.objects.trait.Trait;
import net.tfminecraft.rpcharacters.objects.trait.TraitEffectResolver;
import net.tfminecraft.rpcharacters.utils.Texts;
import net.tfminecraft.rpcharacters.utils.TraitStateFormat;

/** {@code /injuries} lists the player's own injuries, as their character page on the website does. */
public final class InjuriesCommand implements CommandExecutor {

	public static final String COMMAND = "injuries";

	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		if (!(sender instanceof Player player)) {
			Texts.playersOnly(sender);
			return true;
		}
		PlayerData data = PlayerManager.get(player);
		if (data == null || !data.hasActiveCharacter()) {
			Texts.error(player, "injuries.no-character");
			return true;
		}
		RPCharacter character = data.getActiveCharacter();
		// Hidden ones are secret: the website leaves them out too.
		List<Trait> injuries = character.getTraits().stream()
				.filter(trait -> trait.getTraitData().isInjuryKey() && !trait.getTraitData().isHidden())
				.toList();
		if (injuries.isEmpty()) {
			Texts.info(player, "injuries.none", "character", character.getName());
			return true;
		}
		Texts.list(player, "injuries.header", "character", character.getName());
		for (Trait injury : injuries) {
			String name = TraitEffectResolver.resolveDisplayName(character, injury);
			if (injury.hasDuration()) {
				Texts.list(player, "injuries.healing", "injury", name, "time", timeLeft(character, injury));
			} else {
				Texts.list(player, "injuries.permanent", "injury", name);
			}
		}
		return true;
	}

	private static String timeLeft(RPCharacter character, Trait injury) {
		long remaining = character.getDurationRemainingMs(injury.getId());
		// Not started yet: the healing timer is about to set it. Run out: the timer is about to remove it.
		return TraitStateFormat.formatRemaining(remaining < 0L ? injury.getDurationMs() : Math.max(1L, remaining));
	}
}
