package net.tfminecraft.rpcharacters.permadeath;

import java.util.ArrayList;
import java.util.List;

import net.tfminecraft.rpcharacters.utils.RPTexts;
import net.tfminecraft.rpcharacters.utils.Texts;

public final class PermadeathRisk {

	private final int injuryCount;
	private final int chancePercent;
	private final int chancePerInjury;

	public PermadeathRisk(int injuryCount, int chancePercent, int chancePerInjury) {
		this.injuryCount = injuryCount;
		this.chancePercent = chancePercent;
		this.chancePerInjury = chancePerInjury;
	}

	public int getInjuryCount() {
		return injuryCount;
	}

	public int getChancePercent() {
		return chancePercent;
	}

	public int getChancePerInjury() {
		return chancePerInjury;
	}

	public List<String> toLoreLines() {
		List<String> lore = new ArrayList<>();
		lore.add(RPTexts.formatGui(RPTexts.MUTED + "------------------------"));
		lore.add(Texts.line("permadeath-risk.permadeath-risk"));
		lore.add(Texts.line("permadeath-risk.death-permadeath-zone"));
		lore.add(Texts.line("permadeath-risk.injury-count", "injury_count", injuryCount));

		if (chancePercent > 0) {
			lore.add(Texts.line("permadeath-risk.permakill-chance", "chance_percent", chancePercent));
			if (chancePerInjury > 0) {
				lore.add(Texts.line("permadeath-risk.adds-per-injury", "chance_per_injury", chancePerInjury));
			}
		} else {
			lore.add(Texts.line("permadeath-risk.permakill-chance-0"));
		}

		lore.add(Texts.line("permadeath-risk.healing-injuries-may-become"));
		lore.add(Texts.line("permadeath-risk.surgery-treats-healing-injuries"));
		lore.add(Texts.line("permadeath-risk.prosthetics-replace-some-permanent"));

		return lore;
	}
}
