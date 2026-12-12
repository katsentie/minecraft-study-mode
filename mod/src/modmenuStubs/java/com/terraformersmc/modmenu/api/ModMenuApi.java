package com.terraformersmc.modmenu.api;

/** Compile-time stand-in for ModMenu's interface. Not shipped; ModMenu provides the real one. */
public interface ModMenuApi {
    default ConfigScreenFactory<?> getModConfigScreenFactory() {
        return screen -> null;
    }
}
