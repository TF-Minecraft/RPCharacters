package net.tfminecraft.rpcharacters.managers;

import java.time.Duration;
import java.util.function.BiFunction;

import org.bukkit.Sound;
import org.bukkit.entity.Player;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.tfminecraft.rpcharacters.enums.Status;
import net.tfminecraft.rpcharacters.ingest.RosterSyncService;
import net.tfminecraft.rpcharacters.lifecycle.CharacterTransitions;
import net.tfminecraft.rpcharacters.lifecycle.CharacterTransitions.ReviveResult;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.persona.CharacterSlotService;
import net.tfminecraft.rpcharacters.utils.Texts;

/**
 * The staff revive confirmed on the Character Info screen. It reads the estate when the confirm is
 * clicked; a decided estate that has not finished moving offers a one-use "Force revive" link instead.
 */
public final class StaffRevive {
    private static final ClickCallback.Options ONCE = ClickCallback.Options.builder().uses(1)
            .lifetime(Duration.ofMinutes(10)).build();
    static BiFunction<ClickCallback<Audience>, ClickCallback.Options, ClickEvent> clickEvents = ClickEvent::callback;

    private StaffRevive() {}

    static void run(PlayerManager manager, Player staff, RPCharacter character, boolean force) {
        Player owner = character.getOwner();
        PlayerData data = PlayerManager.get(owner);
        if (data == null) {
            Texts.error(staff, "revive.could-not-find-players");
            return;
        }
        ReviveResult result = CharacterTransitions.revive(data, character, force, staff.getName());
        switch (result.status()) {
            case NOT_DEAD -> Texts.error(staff, "revive.character-not-dead");
            case OWNER_OFFLINE -> Texts.error(staff, "revive.owner-must-online-revive");
            case NOT_SAVED -> Texts.error(staff, "revive.revive-could-not-saved");
            case NO_SLOT -> {
                int alive = data.getCharacters(Status.ALIVE).size();
                int max = CharacterSlotService.getMaxAliveCharacters(owner);
                Texts.error(staff, "revive.no-free-character-slots", "player", owner.getName(), "alive", alive, "max", max);
                staff.playSound(staff.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
            }
            case ESTATE_BLOCKED -> {
                Texts.error(staff, "revive.estate-passed-not-finished", "character", character.getName());
                for (String blocker : result.blockers()) Texts.staff(staff, "revive.blocker", "blocker", blocker);
                staff.sendMessage(Texts.part("revive.force")
                        .clickEvent(clickEvents.apply(audience -> {
                            if (audience == staff) run(manager, staff, character, true);
                        }, ONCE)));
            }
            case REVIVED -> revived(manager, staff, owner, data, character, !result.blockers().isEmpty());
        }
        new InventoryManager().characterView(staff, character);
    }

    private static void revived(PlayerManager manager, Player staff, Player owner, PlayerData data, RPCharacter character,
            boolean forced) {
        if (!data.hasActiveCharacter()) {
            data.setActiveCharacter(character);
            net.tfminecraft.rpcharacters.clues.discovery.ClueDiscoveryVisualManager.get().refreshViewer(owner);
            net.tfminecraft.rpcharacters.wardrobe.WardrobeService.refreshActiveAsync(owner);
        }
        manager.savePlayer(owner);
        manager.reevaluateFreeze(owner);
        RosterSyncService.pushRosterForPlayer(owner);
        Texts.staff(staff, forced ? "revive.revived-forced" : "revive.revived", "character", character.getName(), "player", owner.getName());
        Texts.success(owner, "revive.character-revived-staff", "character", character.getName());
    }
}
