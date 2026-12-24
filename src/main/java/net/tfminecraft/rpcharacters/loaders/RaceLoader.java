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
import net.tfminecraft.rpcharacters.objects.races.Race;

public class RaceLoader implements LoaderInterface{
	
	public static List<Race> oList = new ArrayList<>();
	private static final Set<String> reportedMissing = new HashSet<>();
	
	public static List<Race> get(){
		return oList;
	}

	/** Says once per load that a saved race id is missing. */
	public static void reportMissing(String id, Race standIn) {
		if (reportedMissing.add(id.toLowerCase(Locale.ROOT))) {
			logger().severe("Race '" + id + "' is in a character file but not in races.yml. Its characters play as "
					+ standIn.getId() + " and keep their own race in their files until this is fixed and RPCharacters is reloaded.");
		}
	}

	private static Logger logger() {
		return RPCharacters.plugin != null ? RPCharacters.plugin.getLogger() : Logger.getLogger("RPCharacters");
	}
	
	@Override
	public void load(File configFile) {
		oList.clear();
		reportedMissing.clear();
		
		FileConfiguration config = new YamlConfiguration();
        try {
        	config.load(configFile);
        } catch (IOException | InvalidConfigurationException e) {
            logger().severe("Could not read the race file " + configFile + ": " + e.getMessage()
					+ ". Characters can't be loaded until this is fixed and RPCharacters is reloaded; their files stay as they are.");
            return;
        }
        Set<String> set = config.getKeys(false);

		List<String> list = new ArrayList<String>(set);
		
		for(String key : list) {
			if (!config.isConfigurationSection(key)) continue;
			Race o = new Race(key, config.getConfigurationSection(key));
			oList.add(o);
		}
	}

	public static Race getByString(String id) {
		for(Race r : oList) {
			if(r.getId().equalsIgnoreCase(id)) return r;
		}
		return null;
	}

}
