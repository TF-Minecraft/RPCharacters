package net.tfminecraft.rpcharacters.loaders;

import java.io.File;
import java.io.IOException;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import net.tfminecraft.tlibs.interfaces.LoaderInterface;

public final class PartyLoader implements LoaderInterface {

	private static int inviteExpirySeconds = 60;
	private static int maxNameLength = 32;

	@Override
	public void load(File configFile) {
		FileConfiguration config = new YamlConfiguration();
		try {
			config.load(configFile);
		} catch (IOException | InvalidConfigurationException e) {
			e.printStackTrace();
		}

		inviteExpirySeconds = Math.max(1, config.getInt("invite-expiry-seconds", 60));
		maxNameLength = Math.max(1, config.getInt("max-name-length", 32));
	}

	public static int getInviteExpirySeconds() {
		return inviteExpirySeconds;
	}

	public static int getMaxNameLength() {
		return maxNameLength;
	}
}
