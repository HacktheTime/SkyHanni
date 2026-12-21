package at.hannibal2.skyhanni.config.core.config

import at.hannibal2.skyhanni.SkyHanniMod
import at.hannibal2.skyhanni.config.ConfigEditorKeyMapping
import at.hannibal2.skyhanni.utils.KeyboardManager.fullDisplayName
import com.google.gson.annotations.Expose
import com.mojang.blaze3d.platform.InputConstants
import io.github.notenoughupdates.moulconfig.annotations.ConfigEditorSlider
import io.github.notenoughupdates.moulconfig.annotations.ConfigOption
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

data class KeyBind(
    @Expose
    @ConfigOption(name = "Keybind", desc = "The keybind to use for this action")
    @ConfigEditorKeyMapping
    var key: InputConstants.Key = InputConstants.UNKNOWN, // Null means for default Chat Prompt Key → changeable all at once globally with overrides
    @Expose
    @ConfigOption(name = "Expiration Time", desc = "The amount of time after which the action expires (in seconds)")
    @ConfigEditorSlider(5f, 60f, 1f)
    var expirationTime: Int = 10,
) {
    fun getEffectiveKey(): InputConstants.Key {
        if (key != InputConstants.UNKNOWN) return key
        return SkyHanniMod.feature.chat.defaultChatPrompt
    }

    fun getEffectiveExpirationDuration(): Duration {
        return (expirationTime * SkyHanniMod.feature.chat.chatPromptExpirationMultiplier).seconds
    }

    fun getEffectiveKeyString(): String {
        return getEffectiveKey().fullDisplayName
    }
}
