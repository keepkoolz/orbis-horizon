package com.keepkoolz.orbishorizon;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;

import java.util.logging.Level;

/** Translation keys of item names. */
final class ItemNames {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    private ItemNames() {
    }

    /** Translation key of the name an item declares in its JSON, or the key of its id when the item has none. */
    static String key(String itemId) {
        try {
            Item item = Item.getAssetMap().getAsset(itemId);
            if (item != null && item.getTranslationProperties() != null && item.getTranslationProperties().getName() != null) {
                return item.getTranslationProperties().getName();
            }
        } catch (RuntimeException e) {
            LOGGER.at(Level.WARNING).withCause(e).log("Item name %s not read", itemId);
        }
        return "server.items." + itemId + ".name";
    }

    /**
     * Name of an item in a language, for a label the client does not translate itself: English as the fallback (handled by I18nModule),
     * the item id when no text is found or the translations are not available. Keys with and without the "server." prefix are tried.
     * Never throws.
     */
    static String label(String lang, String itemId) {
        String text = translate(lang, key(itemId));
        return text != null ? text : itemId;
    }

    /** Text of a key in a language (English as fallback, handled by I18nModule), null when unknown. Keys with and without the "server." prefix are tried. */
    static String translate(String lang, String key) {
        try {
            I18nModule i18n = I18nModule.get();
            if (i18n == null) {
                return null;
            }
            String text = i18n.getMessage(lang, key);
            if (text == null && key.startsWith("server.")) {
                text = i18n.getMessage(lang, key.substring("server.".length()));
            }
            return text;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }
}
