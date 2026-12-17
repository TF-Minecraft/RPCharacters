package net.tfminecraft.tlibs.feedback;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/**
 * Stands in for the server in tests: it remembers each message and passes chat on as plain text, so a test can look at
 * either. Like {@link SentMessages} it has to sit in this package.
 */
public final class TestDelivery implements MessageDelivery, AutoCloseable {

	private final MessageDelivery before = Message.delivery;
	private final List<SentMessages.Sent> sent = new CopyOnWriteArrayList<>();

	public static TestDelivery install() {
		TestDelivery delivery = new TestDelivery();
		Message.delivery = delivery;
		return delivery;
	}

	public List<SentMessages.Sent> sent() {
		return sent;
	}

	@Override
	public void deliver(CommandSender to, Message message) {
		if (message.isEmpty()) {
			return;
		}
		sent.add(new SentMessages.Sent(to, message));
		if (message.channels().contains(Channel.CHAT)) {
			to.sendMessage(message.plain());
		}
	}

	@Override
	public void hideBossBar(Player player, String id) {
		// Nothing is shown, so there is nothing to hide.
	}

	@Override
	public void close() {
		Message.delivery = before;
	}
}
