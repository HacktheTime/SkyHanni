package at.hannibal2.skyhanni.config

import at.hannibal2.skyhanni.SkyHanniMod
import at.hannibal2.skyhanni.config.core.config.KeyBind
import at.hannibal2.skyhanni.config.core.config.Position
import at.hannibal2.skyhanni.config.core.config.PositionList
import at.hannibal2.skyhanni.config.storage.AchievementStorage
import at.hannibal2.skyhanni.config.storage.CustomTodosStorage
import at.hannibal2.skyhanni.config.storage.OrderedWaypointsRoutes
import at.hannibal2.skyhanni.config.storage.SeenContributorStorage
import at.hannibal2.skyhanni.config.storage.SpecificSeaCreatureStorage
import at.hannibal2.skyhanni.data.HypixelData
import at.hannibal2.skyhanni.data.PetDataStorage
import at.hannibal2.skyhanni.data.jsonobjects.local.FriendsJson
import at.hannibal2.skyhanni.data.jsonobjects.local.JacobContestsJson
import at.hannibal2.skyhanni.data.jsonobjects.local.KnownFeaturesJson
import at.hannibal2.skyhanni.data.jsonobjects.local.VisualWordsJson
import at.hannibal2.skyhanni.features.misc.ContributorManager
import at.hannibal2.skyhanni.features.misc.update.UpdateManager
import at.hannibal2.skyhanni.features.pets.PetDisplayConfigGuiManager
import at.hannibal2.skyhanni.test.command.ErrorManager
import at.hannibal2.skyhanni.utils.ConfigUtils
import at.hannibal2.skyhanni.utils.KeyboardManager
import at.hannibal2.skyhanni.utils.OSUtils
import at.hannibal2.skyhanni.utils.ReflectionUtils.makeAccessible
import at.hannibal2.skyhanni.utils.SimpleTimeMark
import at.hannibal2.skyhanni.utils.SkyHanniLogger
import at.hannibal2.skyhanni.utils.StringFileHandler
import at.hannibal2.skyhanni.utils.collection.CollectionUtils.enumMapOf
import at.hannibal2.skyhanni.utils.json.BaseGsonBuilder
import at.hannibal2.skyhanni.utils.system.PlatformUtils
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.annotations.Expose
import com.google.gson.annotations.SerializedName
import io.github.notenoughupdates.moulconfig.annotations.ConfigLink
import io.github.notenoughupdates.moulconfig.annotations.ConfigOption
import io.github.notenoughupdates.moulconfig.common.RenderContext
import io.github.notenoughupdates.moulconfig.gui.GuiContext
import io.github.notenoughupdates.moulconfig.gui.GuiOptionEditor
import io.github.notenoughupdates.moulconfig.gui.editors.GuiOptionEditorKeybind
import io.github.notenoughupdates.moulconfig.processor.BuiltinMoulConfigGuis
import io.github.notenoughupdates.moulconfig.processor.ConfigProcessorDriver
import io.github.notenoughupdates.moulconfig.processor.MoulConfigProcessor
import io.github.notenoughupdates.moulconfig.processor.ProcessedOption
import io.github.notenoughupdates.moulconfig.processor.ProcessedOptionImpl
import java.io.File
import java.io.IOException
import java.lang.reflect.Field
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import kotlin.reflect.KMutableProperty0
import kotlin.reflect.jvm.javaField
import kotlin.time.Duration.Companion.days

class ConfigManager {
    companion object {
        val gson: Gson = BaseGsonBuilder.gson().create()
    }

    private val logger = SkyHanniLogger("config_manager")

    private val jsonHolder: Map<ConfigFileType, Any> = enumMapOf()

    lateinit var processor: BlockingMoulConfigProcessor
    private var disableSaving = false
    private val pendingSaves = ConcurrentHashMap<ConfigFileType, String>()

    private fun setConfigHolder(type: ConfigFileType, value: Any) {
        require(value.javaClass == type.clazz)
        @Suppress("UNCHECKED_CAST")
        (type.property as KMutableProperty0<Any>).set(value)
        (jsonHolder as MutableMap<ConfigFileType, Any>)[type] = value
    }

    fun firstLoad() {
        if (jsonHolder.isNotEmpty()) {
            logger.log("Loading config despite config being already loaded?")
        }
        SkyHanniMod.configDir.mkdirs()


        for (fileType in ConfigFileType.entries) {
            val clazzInstance = fileType.clazz.getDeclaredConstructor().newInstance()
            setConfigHolder(fileType, firstLoadFile(fileType.file, fileType, clazzInstance))
        }

        recreateConfig()

        try {
            findPositionLinks()
        } catch (e: Exception) {
            ErrorManager.crashInDevEnv("Couldn't load config links") { e }
        }

        deleteOldBackups()
    }

    private fun deleteOldBackups() {
        val file = SkyHanniMod.configDir.resolve("backup")
        OSUtils.deleteExpiredFiles(file, SkyHanniMod.feature.dev.configBackupExpiryTime.days)
    }

    private fun findPositionLinks() {
        var missingConfigLink = false

        ConfigUtils.traverseConfig(SkyHanniMod.feature) { owner, field, _ ->
            if (field.type != Position::class.java &&
                field.type != PositionList::class.java
            ) {
                return@traverseConfig
            }

            val configLink = field.getAnnotation(ConfigLink::class.java)
            if (configLink == null) {
                if (PlatformUtils.isDevEnvironment) {
                    var name = "${field.declaringClass.name}.${field.name}"
                    name = name.replace("at.hannibal2.skyhanni.config.", "")
                    val hasExplanatoryAnnotation = field.getAnnotation(NoConfigLink::class.java) != null
                    if (!hasExplanatoryAnnotation) {
                        println("WEE WOO WEE WOO HIER FEHLT EIN @CONFIGLINK: $name")
                        missingConfigLink = true
                    }
                }
                return@traverseConfig
            }

            val value = field.get(owner) ?: return@traverseConfig
            when (value) {
                is Position -> value.setLink(configLink)
                is PositionList -> value.setLink(configLink)
            }
        }
        if (missingConfigLink) {
            println("")
            println(
                "This crash is here to remind you to fix the missing " +
                    "@ConfigLink annotation over your new config position config element.",
            )
            println("")
            println("Steps to fix:")
            println("1. Search for `WEE WOO WEE WOO` in the console output.")
            println("2. Either add the Config Link.")
            println("3. Or add the @NoConfigLink annotation to the field.")
            println("")
            PlatformUtils.shutdownMinecraft("Missing Config Link")
        }
    }

    private fun firstLoadFile(file: File?, fileType: ConfigFileType, defaultValue: Any): Any {
        val fileName = fileType.fileName
        logger.log("Trying to load $fileName from $file")
        var output: Any? = defaultValue

        if (file!!.exists()) {
            try {
                val text = StringFileHandler(file).load()
                val lenientGson = BaseGsonBuilder.lenientGson().create()
                logger.log("load-$fileName-now")

                output = if (fileType == ConfigFileType.FEATURES) {
                    val jsonObject = lenientGson.fromJson(text, JsonObject::class.java)
                    val newJsonObject = ConfigUpdaterMigrator.fixConfig(jsonObject)
                    fillMissingFromDefaults(defaultValue, newJsonObject, lenientGson)
                    val run = { lenientGson.fromJson(newJsonObject, defaultValue.javaClass) }
                    if (PlatformUtils.isDevEnvironment) {
                        try {
                            run()
                        } catch (e: Throwable) {
                            logger.logError("Failed to read $fileName from $file", e)
                            PlatformUtils.shutdownMinecraft(
                                "Config is corrupt inside development environment. " +
                                    "Maybe you forgot to implement a config migration, or the migration failed. " +
                                    "Cause: ${e.message}",
                            )
                        }
                    } else {
                        run()
                    }
                } else {
                    lenientGson.fromJson(text, defaultValue.javaClass)
                }

                logger.log("Loaded $fileName from file")
            } catch (e: Exception) {
                val backupFile = file.resolveSibling("$fileName-${SimpleTimeMark.now().toMillis()}-backup.json")
                logger.logError(
                    "Exception while reading $file. Will load blank $fileName and save backup to $backupFile",
                    e,
                )
                try {
                    file.copyTo(backupFile)
                } catch (e: Exception) {
                    logger.logError("Could not create backup for $fileName file", e)
                }
            }
        }
        if (output == null) {
            logger.log("Setting $fileName to be blank as it was null. It will be saved once something is written to it")
            output = defaultValue
        }

        return output
    }

    private fun fillMissingFromDefaults(defaults: Any, json: JsonObject, gson: Gson) {
        val fields = generateSequence<Class<*>>(defaults.javaClass) { it.superclass }.flatMap { it.declaredFields.asSequence() }
        for (field in fields.filter { it.isAnnotationPresent(Expose::class.java) }) {
            val value = field.makeAccessible().get(defaults) ?: continue
            val name = field.getAnnotation(SerializedName::class.java)?.value ?: field.name
            when (val existing = json[name]) {
                null -> json.add(name, gson.toJsonTree(value, field.genericType))
                is JsonObject if value.javaClass.name.startsWith("at.hannibal2.skyhanni.config.") ->
                    fillMissingFromDefaults(value, existing, gson)
            }
        }
    }

    fun saveConfig(fileType: ConfigFileType, reason: String, now: Boolean = false) {
        if (now) {
            pendingSaves.remove(fileType)
            writeConfig(fileType, reason)
        } else {
            pendingSaves[fileType] = reason
        }
    }

    fun savePendingConfigs() {
        for (fileType in ConfigFileType.entries) {
            pendingSaves.remove(fileType)?.let { writeConfig(fileType, it) }
        }
    }

    @Synchronized
    private fun writeConfig(fileType: ConfigFileType, reason: String) {
        val data = jsonHolder[fileType] ?: error("Could not find json object for $fileType")
        val json = lazy { gson.toJson(data) }
        try {
            saveFile(fileType.file, fileType.fileName, data, json, reason)
            saveFile(fileType.backupFile, fileType.fileName, data, json, reason)
        } catch (e: ConcurrentModificationException) {
            logger.log("Config changed while saving ${fileType.fileName}, retrying later: ${e.message}")
            pendingSaves.putIfAbsent(fileType, reason)
        }
    }

    private fun saveFile(file: File, fileName: String, data: Any, json: Lazy<String>, reason: String) {
        if (disableSaving) return
        if (HypixelData.hypixelAlpha && !PlatformUtils.isDevEnvironment) return
        logger.log("saveConfig: $reason")
        try {
            logger.log("Saving $fileName file")
            file.parentFile.mkdirs()
            StringFileHandler(file).save(json.value)
            logger.log("Saved $fileName file successfully")
        } catch (e: ClassCastException) {
            ErrorManager.logErrorWithData(
                e,
                "Could not save $fileName file to $file",
                "file" to file,
                "data" to data,
                "dataClass" to data.javaClass,
                "fileName" to fileName,
            )
        } catch (e: IOException) {
            logger.logError("Could not save $fileName file to $file", e)
        }
    }

    fun disableSaving() {
        disableSaving = true
    }

    /**
     * Rebuilds the MoulConfig editor and processor only. Config objects (SkyHanniMod.feature and
     * all nested objects) are not recreated here; they are created once in firstLoad() and remain
     * the same instances for the entire session.
     */
    fun recreateConfig() {
        ConfigGuiManager.editor = null
        PetDisplayConfigGuiManager.invalidate()
        ConfigUtils.clearEditorCache()
        val features = SkyHanniMod.feature
        processor = BlockingMoulConfigProcessor()
        BuiltinMoulConfigGuis.addProcessors(processor)
        UpdateManager.injectConfigProcessor(processor)
        KeyboardManager.injectConfigProcessor(processor)
        val driver = ConfigProcessorDriver(processor)
        driver.warnForPrivateFields = false
        driver.processConfig(features)
    }
}

private fun getBackupFile(file: File): File {
    val parent = file.parentFile
    val fileName = file.nameWithoutExtension
    val now = LocalDate.now()
    val year = now.format(DateTimeFormatter.ofPattern("yyyy"))
    val month = now.format(DateTimeFormatter.ofPattern("MM"))
    val day = now.format(DateTimeFormatter.ofPattern("dd"))

    val directory = File(parent, "backup/$year/$month")

    return File(directory, "$year-$month-$day-${SkyHanniMod.VERSION}-$fileName.json")
}

enum class ConfigFileType(val fileName: String, val clazz: Class<*>, val property: KMutableProperty0<*>) {
    FEATURES("config", SkyHanniConfig::class.java, SkyHanniMod::feature),
    SACKS("sacks", SackData::class.java, SkyHanniMod::sackData),
    FRIENDS("friends", FriendsJson::class.java, SkyHanniMod::friendsData),
    KNOWN_FEATURES("known_features", KnownFeaturesJson::class.java, SkyHanniMod::knownFeaturesData),
    JACOB_CONTESTS("jacob_contests", JacobContestsJson::class.java, SkyHanniMod::jacobContestsData),
    VISUAL_WORDS("visual_words", VisualWordsJson::class.java, SkyHanniMod::visualWordsData),
    PETS("pets", PetDataStorage::class.java, SkyHanniMod::petData),
    STORAGE("storage", StorageData::class.java, SkyHanniMod::storageData),
    ROUTES("routes", OrderedWaypointsRoutes::class.java, SkyHanniMod::orderedWaypointsRoutesData),
    CUSTOM_TODOS("custom_todos", CustomTodosStorage::class.java, SkyHanniMod::customTodos),
    SEA_CREATURES("sea_creature_settings", SpecificSeaCreatureStorage::class.java, SkyHanniMod::seaCreatureStorage),
    ACHIEVEMENTS("achievements", AchievementStorage::class.java, SkyHanniMod::achievementStorage),
    SEEN_CONTRIBUTORS("seen_contributors", SeenContributorStorage::class.java, SkyHanniMod::seenContributorStorage),
    ;

    val file: File by lazy { SkyHanniMod.configDir.resolve("$fileName.json") }
    val backupFile get() = getBackupFile(file)
}

open class BlockingMoulConfigProcessor : MoulConfigProcessor<SkyHanniConfig>(SkyHanniMod.feature) {
    val isDev by lazy { ContributorManager.isSelfDeveloper() }

    @Suppress("ReturnCount")
    override fun createOptionGui(
        processedOption: ProcessedOption,
        field: Field,
        option: ConfigOption,
    ): GuiOptionEditor? {
        var default: GuiOptionEditor
        try {
            default = super.createOptionGui(processedOption, field, option) ?: return null
        } catch (e: Exception) {
            throw Exception("field: ${field.name} appearing class: ${field.declaringClass.simpleName}", e)
        }
        if (processedOption !is ProcessedOptionImpl) return default
        var extraPath = ""
        val categoryParent = processedOption.category.parentCategoryId
        if (categoryParent != null) {
            extraPath = categoryParent.split(".").last() + "."
        }
        extraPath += processedOption.getPath()

        EnforcedConfigValues.isBlockedFromEditing(extraPath)?.let { extraMessage ->
            return GuiOptionEditorBlocked(default, extraMessage)
        }

        if (default is GuiOptionEditorKeybind) {
            if (field.declaringClass == KeyBind::class.java && field.name == "key") {
                default = GuiOptionEditorChatPromptKeybind(default)
            }
        }

        if (!PlatformUtils.isDevEnvironment) {
            if (field.isAnnotationPresent(OnlyDevEnv::class.java)) {
                default = GuiOptionEditorHidden(default)
            }
        }

        EnforcedConfigValues.isBlockedFromEditing(extraPath)?.let { extraMessage ->
            return GuiOptionEditorBlocked(default, extraMessage)
        }

        // Defer heavy dependency/third-party resolution so UI renders immediately.
        return GuiOptionEditorBigDescription(GuiOptionEditorUsedBy(DeferredDependencyEditor(default, field), field), field)
    }

    private inner class DeferredDependencyEditor(
        private val base: GuiOptionEditor,
        private val field: Field,
    ) : GuiOptionEditor(base.getOption()), ConfigBannerProvider {
        @Volatile
        private var resolved: GuiOptionEditor? = null
        @Volatile
        private var started = false

        override fun bannerOffset(): Int =
            ((resolved ?: base) as? ConfigBannerProvider)?.bannerOffset() ?: 0

        private fun ensureStarted() {
            if (started) return
            synchronized(this) {
                if (started) return
                started = true
                Thread({
                    resolved = runCatching { buildDependencyAwareEditor() }.getOrElse { base }
                }, "skyhanni-config-dep-resolver").apply { isDaemon = true }.start()
            }
        }

        private fun buildDependencyAwareEditor(): GuiOptionEditor {
            val thirdPartyDep = resolveThirdPartyDependency(field)
            val dependencyRequirements = FeatureDependencyResolver.resolve(field)

            if (thirdPartyDep == null && dependencyRequirements.isEmpty) return base

            thirdPartyDep?.let { dep ->
                if (isMainToggleField(dep, field)) {
                    return GuiOptionEditorThirdPartyMainToggle(base, dep.thirdParty, dep.message)
                }
            }

            if (!dependencyRequirements.isEmpty) {
                return GuiOptionEditorDependencies(base, dependencyRequirements, field)
            }

            thirdPartyDep?.let { dep ->
                return GuiOptionEditorThirdParty(
                    base,
                    dep.thirdParty,
                    dep.usesMainToggle,
                    dep.requiresMainToggle,
                    dep.message,
                )
            }

            return base
        }

        override fun render(context: RenderContext, x: Int, y: Int, width: Int) {
            ensureStarted()
            (resolved ?: base).render(context, x, y, width)
        }

        override fun renderOverlay(context: RenderContext, x: Int, y: Int, width: Int) {
            (resolved ?: base).renderOverlay(context, x, y, width)
        }

        override fun mouseInput(
            x: Int,
            y: Int,
            width: Int,
            mouseX: Int,
            mouseY: Int,
            mouseEvent: io.github.notenoughupdates.moulconfig.gui.MouseEvent?,
        ): Boolean {
            ensureStarted()
            return (resolved ?: base).mouseInput(x, y, width, mouseX, mouseY, mouseEvent)
        }

        override fun mouseInputOverlay(
            x: Int,
            y: Int,
            width: Int,
            mouseX: Int,
            mouseY: Int,
            mouseEvent: io.github.notenoughupdates.moulconfig.gui.MouseEvent?,
        ): Boolean {
            return (resolved ?: base).mouseInputOverlay(x, y, width, mouseX, mouseY, mouseEvent)
        }

        override fun keyboardInput(event: io.github.notenoughupdates.moulconfig.gui.KeyboardEvent?): Boolean {
            return (resolved ?: base).keyboardInput(event)
        }

        override fun getHeight(): Int {
            return (resolved ?: base).height
        }

        override fun setGuiContext(guiContext: GuiContext) {
            (resolved ?: base).setGuiContext(guiContext)
        }
    }

    private data class ResolvedThirdParty(
        val thirdParty: ThirdParty,
        val usesMainToggle: Boolean,
        val requiresMainToggle: Boolean,
        val message: String,
        val overrideOwner: Class<*>?,
        val overrideFieldName: String?,
    )

    private fun resolveThirdPartyDependency(field: Field): ResolvedThirdParty? {
        var fieldAnno: ThirdPartyDependency? = field.getAnnotation(ThirdPartyDependency::class.java)

        var clazz: Class<*>? = field.declaringClass
        var classAnno: ThirdPartyDependency? = null
        while (clazz != null && classAnno == null) {
            classAnno = clazz.getAnnotation(ThirdPartyDependency::class.java)
            clazz = clazz.enclosingClass
        }

        val source = fieldAnno ?: classAnno ?: return null
        val tp = source.value

        val ownerKClass = when {
            fieldAnno != null && fieldAnno.mainToggleName.isNotBlank() -> fieldAnno.mainToggleOwner
            classAnno != null && classAnno.mainToggleName.isNotBlank() -> classAnno.mainToggleOwner
            else -> null
        }
        val overrideOwner = ownerKClass?.java
        val overrideFieldName = when {
            fieldAnno != null && fieldAnno.mainToggleName.isNotBlank() -> fieldAnno.mainToggleName
            classAnno != null && classAnno.mainToggleName.isNotBlank() -> classAnno.mainToggleName
            else -> null
        }

        val usesMainToggle = overrideFieldName != null || tp.mainToggleField != null

        val requires = when (fieldAnno?.requiresMainToggle ?: classAnno?.requiresMainToggle ?: TriState.AUTO) {
            TriState.YES -> true
            TriState.NO -> false
            TriState.AUTO -> usesMainToggle
        }

        val message = when {
            fieldAnno != null && fieldAnno.message.isNotBlank() -> fieldAnno.message
            classAnno != null && classAnno.message.isNotBlank() -> classAnno.message
            else -> ""
        }

        return ResolvedThirdParty(tp, usesMainToggle, requires, message, overrideOwner, overrideFieldName)
    }

    private fun isMainToggleField(dep: ResolvedThirdParty, field: Field): Boolean {
        if (dep.overrideOwner != null && dep.overrideFieldName != null) {
            val isOwnerMatch = field.declaringClass == dep.overrideOwner ||
                field.declaringClass.name == dep.overrideOwner.name ||
                field.declaringClass.simpleName == dep.overrideOwner.simpleName
            if (isOwnerMatch && field.name == dep.overrideFieldName) return true
        }
        val enumField = dep.thirdParty.mainToggleField ?: return false
        enumField.javaField?.let { javaField ->
            if (javaField.declaringClass == field.declaringClass && javaField.name == field.name) return true
        }
        return enumField.name == field.name && enumField.parameters.firstOrNull()?.type?.classifier == field.declaringClass.kotlin
    }
}
