package dev.recall.mod.compat;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import dev.recall.mod.StudySettings;

/** Mod Menu's config button opens the plain settings screen (the book is one click from there). */
public final class ModMenuEntry implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return StudySettings::new;
    }
}
