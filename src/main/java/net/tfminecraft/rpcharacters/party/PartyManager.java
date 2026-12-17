package net.tfminecraft.rpcharacters.party;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import net.tfminecraft.rpcharacters.loaders.PartyLoader;
import net.tfminecraft.rpcharacters.utils.ClueFormatter;
import net.tfminecraft.rpcharacters.utils.RPTexts;
import net.tfminecraft.rpcharacters.utils.Texts;

public final class PartyManager {

	public static final String PARTY_RESOLVER_ID = "rpcharacters:party";

	private static final PartyManager INSTANCE = new PartyManager();

	private final Map<UUID, Party> memberIndex = new ConcurrentHashMap<>();
	private final Map<UUID, Party> partiesById = new ConcurrentHashMap<>();
	private final Map<UUID, PartyInvite> pendingInvites = new ConcurrentHashMap<>();
	private PartyStore store;

	private PartyManager() {}

	public static PartyManager get() {
		return INSTANCE;
	}

	public synchronized void load(Path file) {
		PartyStore nextStore = new PartyStore(file);
		try {
			List<Party> loaded = nextStore.load();
			memberIndex.clear();
			partiesById.clear();
			pendingInvites.clear();
			for (Party party : loaded) {
				partiesById.put(party.getId(), party);
				for (UUID member : party.getMemberIds()) memberIndex.put(member, party);
			}
			store = nextStore;
		} catch (IOException e) {
			throw new UncheckedIOException("Unable to load persistent parties", e);
		}
	}

	private void save(Party original, Party replacement) {
		if (store == null) return;
		List<Party> proposed = new ArrayList<>(partiesById.values());
		proposed.remove(original);
		if (replacement != null) proposed.add(replacement);
		try {
			store.save(proposed);
		} catch (IOException e) {
			throw new UncheckedIOException("Unable to save persistent parties", e);
		}
	}

	public synchronized Party getParty(UUID memberId) {
		if (memberId == null) {
			return null;
		}
		return memberIndex.get(memberId);
	}

	public synchronized PartyInvite getPendingInvite(UUID targetId) {
		if (targetId == null) {
			return null;
		}
		PartyInvite invite = pendingInvites.get(targetId);
		if (invite == null) {
			return null;
		}
		if (invite.isExpired()) {
			pendingInvites.remove(targetId);
			return null;
		}
		return invite;
	}

	public synchronized PartyResult create(UUID leaderId, String rawName) {
		if (leaderId == null) {
			return PartyResult.fail(Texts.errorText("party.invalid-name"));
		}
		if (memberIndex.containsKey(leaderId)) {
			return PartyResult.fail(Texts.errorText("party.already-in-party"));
		}

		String name = sanitizeName(rawName);
		if (name == null) {
			return PartyResult.fail(Texts.errorText("party.invalid-name"));
		}

		Party party = new Party(UUID.randomUUID(), name, leaderId);
		save(null, party);
		partiesById.put(party.getId(), party);
		memberIndex.put(leaderId, party);
		return PartyResult.ok(Texts.successText("party.created", "name", name));
	}

	public synchronized PartyResult invite(UUID leaderId, UUID targetId) {
		if (leaderId == null || targetId == null) {
			return PartyResult.fail(Texts.errorText("party.target-not-found", "player", ""));
		}
		if (leaderId.equals(targetId)) {
			return PartyResult.fail(Texts.errorText("party.target-in-party"));
		}

		Party party = memberIndex.get(leaderId);
		if (party == null) {
			return PartyResult.fail(Texts.errorText("party.not-in-party"));
		}
		if (!party.isLeader(leaderId)) {
			return PartyResult.fail(Texts.errorText("party.not-leader"));
		}
		if (memberIndex.containsKey(targetId)) {
			return PartyResult.fail(Texts.errorText("party.target-in-party"));
		}

		PartyInvite existing = pendingInvites.get(targetId);
		if (existing != null && !existing.isExpired()) {
			return PartyResult.fail(Texts.errorText("party.target-has-invite"));
		}

		long expiresAt = System.currentTimeMillis() + PartyLoader.getInviteExpirySeconds() * 1000L;
		pendingInvites.put(targetId, new PartyInvite(party.getId(), leaderId, targetId, expiresAt));
		return PartyResult.withNotify(
				PartyResult.Kind.OK,
				Texts.successText("party.invited-leader", "player", displayName(targetId), "name", party.getName()),
				List.of(targetId));
	}

	public synchronized PartyResult join(UUID targetId) {
		if (targetId == null) {
			return PartyResult.fail(Texts.errorText("party.no-invite"));
		}
		if (memberIndex.containsKey(targetId)) {
			return PartyResult.fail(Texts.errorText("party.already-in-party"));
		}

		PartyInvite invite = pendingInvites.get(targetId);
		if (invite == null) {
			return PartyResult.fail(Texts.errorText("party.no-invite"));
		}
		if (invite.isExpired()) {
			pendingInvites.remove(targetId);
			return PartyResult.fail(Texts.errorText("party.invite-expired"));
		}

		Party party = partiesById.get(invite.getPartyId());
		// All membership mutations are synchronized; disband/load also remove their invitations.
		Party proposed = copyParty(party);
		proposed.addMember(targetId);
		save(party, proposed);
		party.addMember(targetId);
		memberIndex.put(targetId, party);
		pendingInvites.remove(targetId);

		List<UUID> notify = new ArrayList<>(party.getMemberIds());
		notify.remove(targetId);
		return PartyResult.withNotify(
				PartyResult.Kind.MEMBER_JOINED,
				Texts.successText("party.joined", "name", party.getName()),
				notify);
	}

	public synchronized PartyResult leave(UUID memberId) {
		if (memberId == null) return PartyResult.fail(Texts.errorText("party.not-in-party"));
		Party party = memberIndex.get(memberId);
		if (party == null) {
			return PartyResult.fail(Texts.errorText("party.not-in-party"));
		}

		if (party.isLeader(memberId)) {
			return disband(party, Texts.line("party.disbanded"));
		}

		removeMember(party, memberId);
		List<UUID> notify = new ArrayList<>(party.getMemberIds());
		return PartyResult.withNotify(
				PartyResult.Kind.MEMBER_LEFT,
				Texts.line("party.member-left", "player", displayName(memberId)),
				notify);
	}

	public synchronized PartyResult kick(UUID leaderId, UUID targetId) {
		if (leaderId == null || targetId == null) {
			return PartyResult.fail(Texts.errorText("party.target-not-found", "player", ""));
		}
		if (leaderId.equals(targetId)) {
			return PartyResult.fail(Texts.errorText("party.cannot-kick-self"));
		}

		Party party = memberIndex.get(leaderId);
		if (party == null) {
			return PartyResult.fail(Texts.errorText("party.not-in-party"));
		}
		if (!party.isLeader(leaderId)) {
			return PartyResult.fail(Texts.errorText("party.not-leader"));
		}
		if (!party.isMember(targetId)) {
			return PartyResult.fail(Texts.errorText("party.target-not-found", "player", displayName(targetId)));
		}

		removeMember(party, targetId);
		return PartyResult.withNotify(
				PartyResult.Kind.MEMBER_KICKED,
				Texts.line("party.member-kicked", "player", displayName(targetId)),
				List.of(targetId));
	}

	public void handleQuit(Player player) {
		if (player == null) {
			return;
		}
		handleQuit(player.getUniqueId());
	}

	public synchronized void handleQuit(UUID memberId) {
		if (memberId == null) {
			return;
		}

		pendingInvites.remove(memberId);
		// Membership and leadership survive disconnects. Only explicit leave/kick removes them.
	}

	public synchronized List<String> buildInfoLines(Party party) {
		List<String> lines = new ArrayList<>();
		if (party == null) {
			return lines;
		}
		lines.add(Texts.line("party.info-header", "name", party.getName(), "leader", displayName(party.getLeaderId())));
		for (UUID memberId : party.getMemberIds()) {
			lines.add(Texts.line("party.info-line", "player", displayName(memberId)));
		}
		return lines;
	}

	static void clearForTests() {
		INSTANCE.memberIndex.clear();
		INSTANCE.partiesById.clear();
		INSTANCE.pendingInvites.clear();
		INSTANCE.store = null;
	}

	private PartyResult disband(Party party, String leaderMessage) {
		List<UUID> notify = new ArrayList<>(party.getMemberIds());
		save(party, null);
		for (UUID memberId : party.getMemberIds()) {
			memberIndex.remove(memberId);
		}
		partiesById.remove(party.getId());
		pendingInvites.entrySet().removeIf(entry -> entry.getValue().getPartyId().equals(party.getId()));
		return PartyResult.withNotify(PartyResult.Kind.DISBANDED, leaderMessage, notify);
	}

	private void removeMember(Party party, UUID memberId) {
		Party proposed = copyParty(party);
		proposed.removeMember(memberId);
		save(party, proposed);
		party.removeMember(memberId);
		memberIndex.remove(memberId);
	}

	private static Party copyParty(Party party) {
		Party copy = new Party(party.getId(), party.getName(), party.getLeaderId());
		for (UUID memberId : party.getMemberIds()) copy.addMember(memberId);
		return copy;
	}

	private static String sanitizeName(String rawName) {
		if (rawName == null) {
			return null;
		}
		String trimmed = ClueFormatter.stripColor(RPTexts.formatGui(rawName.trim()));
		if (trimmed.isEmpty() || trimmed.length() > PartyLoader.getMaxNameLength()) {
			return null;
		}
		return trimmed;
	}

	static String displayName(UUID playerId) {
		if (playerId == null) {
			return Texts.plain("party.unknown-player");
		}
		if (Bukkit.getServer() != null) {
			Player online = Bukkit.getPlayer(playerId);
			if (online != null) {
				return online.getName();
			}
			String offline = Bukkit.getOfflinePlayer(playerId).getName();
			if (offline != null) {
				return offline;
			}
		}
		return playerId.toString();
	}
}
