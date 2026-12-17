package net.tfminecraft.rpcharacters.holder;

import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import net.tfminecraft.rpcharacters.creation.CharacterCreation;
import net.tfminecraft.rpcharacters.creation.Stage;
import net.tfminecraft.rpcharacters.enums.CreationGuiContext;

public class RPCHolder implements InventoryHolder {
    /** The menus, so that clicks never depend on the wording of a title. */
    public enum Menu {
        CHARACTERS, CHARACTER_INFO, CLUES, TRAITS, DEAD_CHARACTERS, CONFIRM, CREATION_SUMMARY, STAGE
    }

    private final Player owner;
    private final Menu menu;
    private final Stage stage;
    private boolean overridden = false;
    private final CharacterCreation creation;
    private final CreationGuiContext context;

    public RPCHolder(Player p, Menu menu) {
        this(p, menu, null, null, CreationGuiContext.NONE);
    }

    public RPCHolder(Player p, Stage stage) {
        this(p, Menu.STAGE, stage, null, CreationGuiContext.NONE);
    }

    public RPCHolder(Player p, Menu menu, CharacterCreation creation, CreationGuiContext context) {
        this(p, menu, null, creation, context);
    }

    public RPCHolder(Player p, Menu menu, Stage stage, CharacterCreation creation) {
        this(p, menu, stage, creation, CreationGuiContext.NONE);
    }

    private RPCHolder(Player p, Menu menu, Stage stage, CharacterCreation creation, CreationGuiContext context) {
        this.owner = p;
        this.menu = menu;
        this.stage = stage;
        this.creation = creation;
        this.context = context;
    }

    /** Which menu an inventory is, or null when it is not one of these. */
    public static Menu menuOf(Inventory inventory) {
        return inventory.getHolder() instanceof RPCHolder holder ? holder.menu : null;
    }

    public Menu getMenu() {
        return menu;
    }

    public Player getOwner() {
        return owner;
    }

    public Stage getStage() {
        return stage;
    }

    public CharacterCreation getCreation() {
        return creation;
    }

    public CreationGuiContext getContext() {
        return context;
    }

    public void override() {
        overridden = true;
    }

    public boolean isOverridden() {
        return overridden;
    }

    @Override
    public Inventory getInventory() {
        return null;
    }
}
