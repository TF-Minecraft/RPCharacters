package net.tfminecraft.rpcharacters.chat;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import net.tfminecraft.rpcharacters.Cache;
import net.tfminecraft.rpcharacters.loaders.ChatLoader;
import net.tfminecraft.rpcharacters.utils.Texts;

public final class ChatChannelCommandHandler implements CommandExecutor, TabCompleter {

	private static final String CHANNEL_COMMAND = "channel";
	private static final String TOGGLE_COMMAND = "channeltoggle";

	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		if (!(sender instanceof Player player)) {
			Texts.playersOnly(sender);
			return true;
		}

		String name = command.getName().toLowerCase(Locale.ROOT);
		if (CHANNEL_COMMAND.equals(name)) {
			return handleChannelSwitch(player, label, args);
		}
		if (TOGGLE_COMMAND.equals(name)) {
			return handleChannelToggle(player, label, args);
		}
		return true;
	}

	private boolean handleChannelSwitch(Player player, String label, String[] args) {
		if (!Cache.chatChannelSwitcherEnabled) {
			Texts.error(player, "chat.channel-switch-disabled");
			return true;
		}

		if (args == null || args.length == 0) {
			ChatChannel active = ChatChannelPreferenceManager.get().getActiveChannel(player);
			String activeId = active != null ? active.getId() : Cache.chatDefaultChannel;
			Texts.info(player, "chat.current-channel", "channel", activeId);
			return true;
		}

		if (args.length != 1) {
			Texts.usage(player, "chat.invalid-use", "usage", label + " <channel>");
			return true;
		}

		String channelId = resolveChannelId(args[0]);
		if (channelId == null || !Cache.chatSwitchableChannels.contains(channelId)) {
			Texts.error(player, "chat.invalid-channel", "channels", String.join(", ", Cache.chatSwitchableChannels));
			return true;
		}

		ChatChannel channel = ChatLoader.getChannel(channelId);
		if (channel == null) {
			Texts.error(player, "chat.invalid-channel", "channels", String.join(", ", Cache.chatSwitchableChannels));
			return true;
		}
		if (!channel.getUsePermission().isBlank() && !player.hasPermission(channel.getUsePermission())) {
			Texts.error(player, "chat.cannot-chat-channel");
			return true;
		}

		String current = ChatChannelPreferenceManager.get().getSwitchedChannelId(player);
		if (channelId.equals(current) || (current == null && channelId.equals(Cache.chatDefaultChannel))) {
			Texts.denied(player, "chat.already-switched");
			return true;
		}

		ChatChannelPreferenceManager.get().setSwitchedChannel(player, channelId);
		Texts.success(player, "chat.switched", "channel", channelId);
		return true;
	}

	private boolean handleChannelToggle(Player player, String label, String[] args) {
		if (!Cache.chatChannelTogglerEnabled) {
			Texts.error(player, "chat.channel-toggle-disabled");
			return true;
		}

		if (args == null || args.length != 1) {
			Texts.usage(player, "chat.invalid-use", "usage", label + " <channel>");
			return true;
		}

		String channelId = resolveChannelId(args[0]);
		if (channelId == null || !Cache.chatToggleableChannels.contains(channelId)) {
			Texts.error(player, "chat.invalid-channel", "channels", String.join(", ", Cache.chatToggleableChannels));
			return true;
		}

		if (ChatLoader.getChannel(channelId) == null) {
			Texts.error(player, "chat.invalid-channel", "channels", String.join(", ", Cache.chatToggleableChannels));
			return true;
		}

		boolean visible = ChatChannelPreferenceManager.get().toggleChannelVisibility(player, channelId);
		if (visible) {
			Texts.success(player, "chat.toggled-on", "channel", channelId);
		} else {
			Texts.info(player, "chat.toggled-off", "channel", channelId);
		}
		return true;
	}

	private static String resolveChannelId(String input) {
		if (input == null || input.isBlank()) {
			return null;
		}
		String normalized = input.toLowerCase(Locale.ROOT);
		if (ChatLoader.getChannel(normalized) != null) {
			return normalized;
		}
		String fromCommand = ChatLoader.resolveChannelFromCommand(normalized);
		return fromCommand != null ? fromCommand : null;
	}

	@Override
	public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
		if (!(sender instanceof Player) || args.length != 1) {
			return List.of();
		}
		String name = command.getName().toLowerCase(Locale.ROOT);
		List<String> options = CHANNEL_COMMAND.equals(name) && Cache.chatChannelSwitcherEnabled
				? Cache.chatSwitchableChannels
				: TOGGLE_COMMAND.equals(name) && Cache.chatChannelTogglerEnabled ? Cache.chatToggleableChannels : List.of();
		String prefix = args[0].toLowerCase(Locale.ROOT);
		return options.stream()
				.filter(option -> ChatLoader.getChannel(option) != null)
				.filter(option -> !CHANNEL_COMMAND.equals(name)
						|| ChatLoader.getChannel(option).getUsePermission().isBlank()
						|| sender.hasPermission(ChatLoader.getChannel(option).getUsePermission()))
				.filter(option -> option.toLowerCase(Locale.ROOT).startsWith(prefix))
				.collect(Collectors.toList());
	}
}
