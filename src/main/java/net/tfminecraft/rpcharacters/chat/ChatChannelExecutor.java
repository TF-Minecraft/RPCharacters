package net.tfminecraft.rpcharacters.chat;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import net.tfminecraft.rpcharacters.managers.CreationManager;
import net.tfminecraft.rpcharacters.utils.Texts;

public final class ChatChannelExecutor implements CommandExecutor {

	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		if (!(sender instanceof Player player)) {
			Texts.playersOnly(sender);
			return true;
		}

		String raw = "/" + label;
		if (args != null && args.length > 0) {
			raw = raw + " " + String.join(" ", args);
		}

		ParsedChannelCommand parsed = ChatChannelCommandParser.parse(raw);
		if (parsed == null) {
			return true;
		}

		if (!parsed.hasMessage()) {
			Texts.usage(player, "chat.usage-message", "label", parsed.label());
			return true;
		}

		if (CreationManager.activeCreators.containsKey(player)
				&& !CreationManager.isChatInputStage(player)) {
			CreationManager.sendChatBlockedDuringCreationHint(player);
			return true;
		}

		ChatManager.dispatch(player, parsed.channel(), parsed.message(), true);
		return true;
	}
}
