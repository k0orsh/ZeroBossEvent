package dev.zeroboss.zeroevent;

import dev.zeroboss.zeroevent.command.ZeroEventCommands;
import dev.zeroboss.zeroevent.config.ModConfig;
import dev.zeroboss.zeroevent.event.EventController;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ZeroBossEvent implements ModInitializer {
	public static final String MOD_ID = "zerobossevent";
	public static final Logger LOGGER = LoggerFactory.getLogger("ZeroBossEvent");

	@Override
	public void onInitialize() {
		ModConfig config = ModConfig.load();
		EventController.register();
		ZeroEventCommands.register();
		LOGGER.info("ZeroBossEvent loaded (server, configVersion={}, freezeCenterOnPlayer={}, maceReduction={}%, maceMax={})",
				ModConfig.configVersion(),
				config.cutscene.freezeCenterOnPlayer,
				config.boss.maceDamageReductionPercent,
				config.boss.maceMaxDamage);
	}
}
