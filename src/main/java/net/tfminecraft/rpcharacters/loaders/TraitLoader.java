package net.tfminecraft.rpcharacters.loaders;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import net.tfminecraft.tlibs.interfaces.LoaderInterface;
import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.objects.trait.Trait;

public class TraitLoader implements LoaderInterface{
	
	private static final String KEPT = " Characters keep these traits in their files, but they do nothing"
			+ " until this is fixed and RPCharacters is reloaded.";

	public static List<Trait> oList = new ArrayList<>();
	/** True when a trait file could not be read in the last load; that error already explains missing traits. */
	private static boolean failed;
	private static final Set<String> reportedMissing = new HashSet<>();
	
	public static List<Trait> get(){
		return oList;
	}

	/** Replaces the loaded traits with those in the folder. An unreadable folder is an error, not an empty one. */
	public void loadFolder(File folder) {
		oList.clear();
		reportedMissing.clear();
		failed = false;
		File[] files = folder.listFiles();
		if (files == null) {
			fail("Could not read the trait folder " + folder + ".");
			return;
		}
		for (File file : files) {
			if (!file.isDirectory()) {
				load(file);
			}
		}
	}

	/** Says once per load that a saved trait id is missing, unless a broken file already explains it. */
	public static void reportMissing(String id) {
		if (!failed && reportedMissing.add(id.toLowerCase(Locale.ROOT))) {
			logger().warning("Trait '" + id + "' is in a character file but in no trait file." + KEPT);
		}
	}

	private static void fail(String message) {
		failed = true;
		logger().severe(message + KEPT);
	}

	private static Logger logger() {
		return RPCharacters.plugin != null ? RPCharacters.plugin.getLogger() : Logger.getLogger("RPCharacters");
	}
	
	@Override
	public void load(File configFile) {
		
		FileConfiguration config = new YamlConfiguration();
        try {
        	config.load(configFile);
        } catch (IOException | InvalidConfigurationException e) {
            fail("Could not read the trait file " + configFile + ": " + e.getMessage() + ".");
            return;
        }
        Set<String> set = config.getKeys(false);

		if (set.isEmpty()) {
			fail("The trait file " + configFile + " has no traits in it.");
		}
		List<String> list = new ArrayList<String>(set);
		
		for(String key : list) {
			if (!config.isConfigurationSection(key)) continue;
			try {
				oList.add(new Trait(key, config.getConfigurationSection(key)));
			} catch (RuntimeException e) {
				fail("Could not read the trait '" + key + "' in " + configFile + ": " + e + ".");
			}
		}
	}

	public static Trait getByString(String id) {
		for(Trait t : oList) {
			if(t.getId().equalsIgnoreCase(id)) return t;
		}
		return null;
	}

}
