package net.tfminecraft.rpcharacters.estate;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import com.google.common.hash.Hashing;

import net.tfminecraft.tlibs.character.estate.EstateState;
import net.tfminecraft.rpcharacters.utils.Texts;

/**
 * Hands stripped bodies to their recipients, one batch of free storage slots per collect. The remaining
 * collection is written durably before any item is given, so a crash can lose at most the batch just
 * handed over and never duplicates it; each batch is logged with stack hashes (design R16).
 */
final class EstateCollections {
    private final EstateBook book;
    private final Function<byte[], ItemStack> decode;
    private final Consumer<UUID> rosterPush;
    private final Logger logger;

    EstateCollections(EstateBook book, Function<byte[], ItemStack> decode, Consumer<UUID> rosterPush, Logger logger) {
        this.book = book;
        this.decode = decode;
        this.rosterPush = rosterPush;
        this.logger = logger;
    }

    /** Collections addressed to this character with items left, oldest death first. */
    List<EstateRecord> waitingFor(UUID characterId) {
        return book.all().stream()
                .filter(r -> r.body != null && r.body.collectable() && !r.body.stacks.isEmpty()
                        && r.body.addressedTo != null && r.body.addressedTo.ref().characterId().equals(characterId))
                .sorted(Comparator.comparing((EstateRecord r) -> r.createdAt))
                .toList();
    }

    /** {@code /estate collect} by the recipient character's current session. */
    String collect(Player player, UUID characterId) {
        List<EstateRecord> waiting = waitingFor(characterId);
        if (waiting.isEmpty()) return notYet(player.getUniqueId(), characterId);
        return deliver(player, waiting.getFirst(), "recipient " + characterId);
    }

    /**
     * Why nothing can be collected yet, for an estate that will give this character something. Wills are secret,
     * so an estate not yet decided is named only to an heir on the testator's own account.
     */
    private String notYet(UUID account, UUID characterId) {
        Instant now = book.now();
        for (EstateRecord record : book.all()) {
            if (record.revivedAt != null) continue;
            if ((record.state == EstateState.OPEN || record.state == EstateState.HELD) && characterId.equals(record.willHeir)
                    && account.equals(record.testator.ownerId())) {
                if (record.state == EstateState.HELD) {
                    return Texts.plain("estate.held", "name", record.name);
                }
                if (now.isBefore(record.dueAt)) {
                    return Texts.plain("estate.not-due", "name", record.name, "time", in(Duration.between(now, record.dueAt)));
                }
                return Texts.plain("estate.due", "name", record.name);
            }
            if (record.settling() && record.decision.property().recipient().character()
                    .filter(ref -> ref.characterId().equals(characterId)).isPresent()) {
                EstateRecord.Report body = record.participants.get(BodyEstate.ID);
                if (body == null || body.settles(record.decision.revision())) continue;
                return body.outcome().equals("BLOCKED")
                        ? Texts.plain("estate.needs-staff", "name", record.name)
                        : Texts.plain("estate.in-progress", "name", record.name);
            }
        }
        return Texts.plain("estate.no-inheritance-collect");
    }

    /** "in 40 minutes", "in about 17 hours", "in about 3 days". */
    static String in(Duration left) {
        long minutes = Math.max(1, (left.toSeconds() + 59) / 60);
        if (minutes == 1) return Texts.plain("estate.in-minute");
        if (minutes < 90) return Texts.plain("estate.in-minutes", "count", minutes);
        long hours = Math.round(minutes / 60.0);
        if (hours < 48) return Texts.plain("estate.in-hours", "count", hours);
        return Texts.plain("estate.in-days", "count", Math.round(hours / 24.0));
    }

    /**
     * {@code /estate collect <deathId>} by staff, for a collection no character can collect: parked for staff,
     * or {@code stranded} with a recipient who is not alive and whose own estate will never re-address it.
     */
    String collectAsStaff(Player staff, EstateRecord record, boolean stranded) {
        if (record.body == null || !record.body.collectable() || record.body.stacks.isEmpty()) {
            return Texts.plain("estate.nothing-to-collect");
        }
        if (record.body.addressedTo != null && !stranded) {
            return Texts.plain("estate.collection-belongs-collect-themselves", "name", record.body.addressedTo.name());
        }
        return deliver(staff, record, "staff " + staff.getName());
    }

    private String deliver(Player player, EstateRecord record, String by) {
        PlayerInventory inventory = player.getInventory();
        ItemStack[] storage = inventory.getStorageContents();
        List<Integer> free = new ArrayList<>();
        for (int slot = 0; slot < storage.length; slot++) {
            if (storage[slot] == null || storage[slot].isEmpty()) free.add(slot);
        }
        if (free.isEmpty()) return Texts.plain("estate.make-room-inventory-then");
        int count = Math.min(free.size(), record.body.stacks.size());
        List<String> batch = record.body.stacks.subList(0, count);
        List<ItemStack> items = new ArrayList<>();
        List<String> hashes = new ArrayList<>();
        try {
            for (String stack : batch) {
                byte[] bytes = Base64.getDecoder().decode(stack);
                items.add(decode.apply(bytes));
                hashes.add(Hashing.sha256().hashBytes(bytes).toString());
            }
        } catch (RuntimeException error) {
            logger.log(Level.SEVERE, "Estate collection " + record.deathId + " holds an unreadable stack", error);
            return Texts.plain("estate.inheritance-needs-staff-attention");
        }
        try {
            EstateRecord next = EstateBook.edit(record);
            next.body.stacks = new ArrayList<>(record.body.stacks.subList(count, record.body.stacks.size()));
            next.body.delivered += count;
            book.save(next);
        } catch (IOException error) {
            logger.log(Level.SEVERE, "Estate collection " + record.deathId + " was not saved; nothing handed over", error);
            return Texts.plain("estate.inheritance-could-not-saved");
        }
        for (int i = 0; i < count; i++) inventory.setItem(free.get(i), items.get(i));
        player.saveData();
        book.log("collections.log", record.deathId + " " + by + " to " + player.getUniqueId() + " " + hashes);
        rosterPush.accept(record.testator.ownerId());
        int left = record.body.stacks.size() - count;
        String stacks = count == 1 ? Texts.plain("estate.stack") : Texts.plain("estate.stacks", "count", count);
        return left == 0 ? Texts.plain("estate.collected", "stacks", stacks, "name", record.name)
                : Texts.plain("estate.collected-part", "stacks", stacks, "name", record.name, "left", left);
    }
}
