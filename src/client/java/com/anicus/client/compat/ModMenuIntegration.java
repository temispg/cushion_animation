package com.anicus.client.compat;

import com.anicus.client.gui.CushionConfigScreen;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * Optional Mod Menu integration. Only loaded by Fabric when Mod Menu is present.
 */
public final class ModMenuIntegration implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return CushionConfigScreen::new;
	}
}
