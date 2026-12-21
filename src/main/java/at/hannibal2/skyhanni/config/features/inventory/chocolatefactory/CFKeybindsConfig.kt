package at.hannibal2.skyhanni.config.features.inventory.chocolatefactory

import at.hannibal2.skyhanni.config.ConfigEditorKeyMapping
import at.hannibal2.skyhanni.config.FeatureDependencyRequirement
import at.hannibal2.skyhanni.config.FeatureToggle
import at.hannibal2.skyhanni.utils.InputKeys
import com.google.gson.annotations.Expose
import com.mojang.blaze3d.platform.InputConstants
import io.github.notenoughupdates.moulconfig.annotations.ConfigEditorBoolean
import io.github.notenoughupdates.moulconfig.annotations.ConfigOption

@FeatureDependencyRequirement("CFConfig#enabled")
class CFKeybindsConfig {
    @Expose
    @ConfigOption(
        name = "Enabled",
        desc = "In the Chocolate Factory, press buttons with your number row on the keyboard to upgrade the rabbits.",
    )
    @ConfigEditorBoolean
    @FeatureToggle
    var enabled: Boolean = false

    @Expose
    @ConfigOption(name = "Key 1", desc = "Key for Rabbit Bro.")
    @ConfigEditorKeyMapping(defaultKey = InputConstants.KEY_1)
    @FeatureDependencyRequirement("#enabled")
    var key1 = InputKeys.KEY_1

    @Expose
    @ConfigOption(name = "Key 2", desc = "Key for Rabbit Cousin.")
    @ConfigEditorKeyMapping(defaultKey = InputConstants.KEY_2)
    @FeatureDependencyRequirement("#enabled")
    var key2 = InputKeys.KEY_2

    @Expose
    @ConfigOption(name = "Key 3", desc = "Key for Rabbit Sis.")
    @ConfigEditorKeyMapping(defaultKey = InputConstants.KEY_3)
    @FeatureDependencyRequirement("#enabled")
    var key3 = InputKeys.KEY_3

    @Expose
    @ConfigOption(name = "Key 4", desc = "Key for Rabbit Daddy.")
    @ConfigEditorKeyMapping(defaultKey = InputConstants.KEY_4)
    @FeatureDependencyRequirement("#enabled")
    var key4 = InputKeys.KEY_4

    @Expose
    @ConfigOption(name = "Key 5", desc = "Key for Rabbit Granny.")
    @ConfigEditorKeyMapping(defaultKey = InputConstants.KEY_5)
    @FeatureDependencyRequirement("#enabled")
    var key5 = InputKeys.KEY_5

    @Expose
    @ConfigOption(name = "Key 6", desc = "Key for Rabbit Uncle.")
    @ConfigEditorKeyMapping(defaultKey = InputConstants.KEY_6)
    @FeatureDependencyRequirement("#enabled")
    var key6 = InputKeys.KEY_6

    @Expose
    @ConfigOption(name = "Key 7", desc = "Key for Rabbit Dog.")
    @ConfigEditorKeyMapping(defaultKey = InputConstants.KEY_7)
    @FeatureDependencyRequirement("#enabled")
    var key7 = InputKeys.KEY_7
}
