package dev.zanokuro.skychat.config;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import dev.zanokuro.skychat.SkyChatClient;

/**
 * Optional Mod Menu integration opening SkyChat's native {@link SkyChatConfigScreen}.
 * Only loaded by Fabric Loader when Mod Menu is installed.
 */
public final class SkyChatModMenuIntegration implements ModMenuApi {

	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return SkyChatClient::createConfigScreen;
	}
}
