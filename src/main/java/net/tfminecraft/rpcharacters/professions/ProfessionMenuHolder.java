package net.tfminecraft.rpcharacters.professions;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/** Marks the profession menus, so that clicks never depend on the wording of a title. */
final class ProfessionMenuHolder implements InventoryHolder {

	private final ProfessionDefinition profession;

	/** {@code profession} is the one whose upgrades are shown, or null for the list of professions. */
	ProfessionMenuHolder(ProfessionDefinition profession) {
		this.profession = profession;
	}

	ProfessionDefinition profession() {
		return profession;
	}

	@Override
	public Inventory getInventory() {
		return null;
	}
}
