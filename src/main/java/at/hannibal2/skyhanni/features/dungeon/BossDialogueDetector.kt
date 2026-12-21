package at.hannibal2.skyhanni.features.dungeon

import at.hannibal2.skyhanni.SkyHanniMod
import at.hannibal2.skyhanni.api.event.HandleEvent
import at.hannibal2.skyhanni.data.IslandType
import at.hannibal2.skyhanni.data.PartyApi
import at.hannibal2.skyhanni.events.chat.SkyHanniChatEvent
import at.hannibal2.skyhanni.events.dungeon.DungeonCompleteEvent
import at.hannibal2.skyhanni.events.dungeon.DungeonStartEvent
import at.hannibal2.skyhanni.skyhannimodule.SkyHanniModule
import at.hannibal2.skyhanni.utils.HypixelCommands
import at.hannibal2.skyhanni.utils.RegexUtils.find
import at.hannibal2.skyhanni.utils.RegexUtils.matchMatcher
import at.hannibal2.skyhanni.utils.repopatterns.RepoPattern

@SkyHanniModule
object BossDialogueDetector {

    private val config get() = SkyHanniMod.feature.dungeon.bossDialogueDetector

    private val patternGroup = RepoPattern.group("dungeon.boss.dialogue")

    /**
     * Matches the [BOSS] prefix in chat messages with color codes.
     * Captures the boss name and dialogue text.
     *
     * REGEX-TEST: §c[BOSS] Sadan§r§f: So you made it all the way here...
     * REGEX-TEST: §c[BOSS] Bonzo§r§f: Gratz for making it this far
     * REGEX-TEST: §4[BOSS] Necron§r§c: You went further than any human before
     */
    private val bossMessagePattern by patternGroup.pattern(
        "bossmessage",
        "§[c4]\\[BOSS] (?<boss>[^§]+)§r§[fc]: (?<dialogue>.+)",
    )

    /**
     * A party member starts traveling to another island in the middle of the
     * run. The username and the destination are intentionally ignored.
     *
     * WRAPPED-REGEX-TEST: "  §9§l» §aSmoothEgg §eis traveling to §aPrivate Island §e§lFOLLOW"
     */
    private val partyTravelPattern by patternGroup.pattern(
        "party.travel",
        "is traveling to .+FOLLOW",
    )

    /**
     * A party member disconnects and becomes a ghost.
     *
     * REGEX-TEST: ☠ SmoothEgg disconnected and became a ghost.
     */
    private val partyGhostPattern by patternGroup.pattern(
        "party.ghost",
        "disconnected and became a ghost",
    )

    private var lastBoss: DungeonFloor? = null
    private val sentPhaseWarnings = mutableSetOf<String>()
    private var finalPhaseWarped = false
    private var partyMemberLeft = false

    // region Dialogue line lists

    private val watcherIntroLines = listOf(
        "Ah, you've finally arrived.",
        "Ah, we meet again...",
        "So you made it this far...",
        "You've managed to scratch and claw your way here",
        "I'm starting to get tired of seeing you around here",
        "Oh... hello? You've arrived too early",
        "Things feel a little more roomy now",
        "Congratulations, you made it through the Entrance",
    )

    private const val WATCHER_WIN_LINE = "You have proven yourself. You may pass."

    private val watcherSummonLines = listOf(
        "You'll do",
        "This guy looks like a fighter",
        "Let's see how you can handle this",
        "Go, fight!",
        "Hmmm... This one!",
        "Go and live again",
    )

    private const val WATCHER_STOP_LINE = "That will be enough for now"

    private val bonzoIntroLines = listOf(
        "Gratz for making it this far, but I'm basically unbeatable",
        "I don't even need to fight, this is the life",
        "I can summon lots of undead",
    )

    private val bonzoSecondPhaseLines = listOf(
        "Hoho, looks like you killed me",
        "You fools!",
        "You fell victim to one of the classic blunders",
        "Check mate",
        "I can revive myself and become much stronger",
    )

    /**
     * The last line the boss speaks in its final phase, right before the
     * dungeon ends. The remaining after-kill dialogue only plays after the
     * run has already ended and is intentionally ignored.
     */
    private const val BONZO_WARP_LINES = "Sike!"

    private val scarfIntroLines = listOf(
        "This is where the journey ends for you, Adventurers",
        "The last few who tried fighting me are now in those Crypts",
        "If you can beat my Undeads, I'll personally grant you the privilege to replace them",
        "ARISE, MY CREATIONS",
        "This should be interesting",
    )

    private const val SCARF_WARP_LINE = "Did you forget? I was taught by the best! Let's dance."

    private val professorIntroLines = listOf(
        "I was burdened with terrible news recently",
        "My most talented student",
        "I'll show you real power",
    )

    private val professorPhase2Lines = listOf(
        "Oh? You found my Guardians' one weakness",
        "Even if you took my barrier down, I can still fight",
        "This time I'll be your opponent",
    )
    private const val PROFESSOR_WARP_LINE = "The process is irreversible, but I'll be stronger than a Wither now!"

    private val thornIntroLines = listOf(
        "Welcome Adventurers! I am Thorn, the Spirit! And host of the Vegan Trials",
        "My Arena is the most entertaining place in all the Catacombs",
        "Today you'll be our spectacle",
        "Dance! Dance with my Spirit animals",
        "And may you perish in a delightful way",
    )

    private const val THORN_WARP_LINE = "The process is irreversible, but I'll be stronger than a Wither now"

    private val lividWelcomeLines = listOf(
        "Welcome, you arrived right on time",
        "I am Livid, the Master of Shadows",
        "This Orb you see, is Thorn, or what is left of him",
        "In a way, I have to thank you for getting rid of him",
        "I can now turn those Spirits into shadows of myself",
        "I respect you for making it to here, but I'll be your undoing",
    )

    private val sadanIntroLines = listOf(
        "So you made it all the way here... Now you wish to defy me? Sadan?!",
        "The audacity! I have been the ruler of these floors for a hundred years",
        "I am the bridge between this realm and the world below! You shall not pass",
    )

    private val sadanPhase2Lines = listOf(
        "ENOUGH!",
        "My giants! Unleashed!",
    )

    private val sadanPhase3Lines = listOf(
        "You did it. I understand now, you have earned my respect",
        "If only you had become my disciples instead of this incompetent bunch",
        "Maybe in another life. Until then, meet my ultimate corpse",
        "I'm sorry but I need to concentrate. I wish it didn't have to come to this",
    )

    private const val SADAN_WARP_LINE = "I'm sorry but I need to concentrate. I wish it didn't have to come to this."

    private val necronIntroLines = listOf(
        "Finally, I heard so much about you. The Eye likes you very much",
        "You went further than any human before, congratulations",
        "I'm afraid, your journey ends now",
        "Goodbye",
    )

    private const val NECRON_WARP_LINE = "I'm afraid, your journey ends now."

    // endregion

    private fun matchesAny(dialogue: String, lines: List<String>): Boolean =
        lines.any { dialogue.contains(it) }

    private fun resetState() {
        lastBoss = null
        sentPhaseWarnings.clear()
        finalPhaseWarped = false
    }

    /**
     * Resets everything for a new dungeon run, including the party-left
     * activation, so the detector starts out inactive again.
     */
    private fun resetAllState() {
        resetState()
        partyMemberLeft = false
    }

    private fun sendPartyChat(message: String) {
        HypixelCommands.partyChat(message)
    }

    /**
     * Sends [message] to party chat at most once per boss fight, so repeated
     * dialogue lines from the same phase do not re-announce the phase.
     */
    private fun sendPhaseWarning(message: String) {
        if (message in sentPhaseWarnings) return
        sentPhaseWarnings.add(message)
        sendPartyChat(message)
    }

    private fun performWarp() {
        if (PartyApi.isPartyLeader()) PartyApi.warp()
        else if (config.noPartyLeaderActive) {
            HypixelCommands.partyChat("!warp", prefix = false)
            HypixelCommands.partyChat("^SH Dungeon Boss Defeated Warp", prefix = false)
        }
    }

    @HandleEvent(onlyOnIsland = IslandType.CATACOMBS)
    private fun onChat(event: SkyHanniChatEvent.Allow) {
        if (!config.enabled) return
        if (!(config.noPartyLeaderActive || PartyApi.isPartyLeader())) return
        if (!DungeonApi.inDungeon()) error("How? We watch in catacombs?")

        val message = event.message

        if (!partyMemberLeft) {
            partyMemberLeft = partyTravelPattern.find(message) || partyGhostPattern.find(message)
            return
        }

        val (bossName, dialogue) = parseBossMessage(message) ?: return

        val expectedBoss = DungeonFloor.byBossName(bossName)

        if (bossName == "The Watcher") {
            handleWatcherDialogue(dialogue)
            return
        }

        if (expectedBoss == null || expectedBoss != DungeonApi.getCurrentBoss()) return

        if (expectedBoss != lastBoss) {
            resetState()
            lastBoss = expectedBoss
        }

        handleFloorDialogue(expectedBoss, dialogue)
    }

    private fun parseBossMessage(message: String): Pair<String, String>? {
        var bossName: String? = null
        var dialogue: String? = null
        bossMessagePattern.matchMatcher(message) {
            bossName = group("boss")
            dialogue = group("dialogue")
        }
        val name = bossName ?: return null
        val text = dialogue ?: return null
        return Pair(name.trim(), text.trim())
    }

    private fun handleWatcherDialogue(dialogue: String) {
        if (DungeonApi.getCurrentBoss() == DungeonFloor.E) {
            handleWatcherAsBoss(dialogue)
        } else {
            handleWatcherAsMiniBoss(dialogue)
        }
    }

    private fun handleWatcherAsBoss(dialogue: String) {
        when {
            matchesAny(dialogue, watcherIntroLines) -> {
                if (config.warnPhases || config.warnWatcherStart) {
                    sendPhaseWarning("Watcher fight started!")
                }
            }
            dialogue.contains(WATCHER_WIN_LINE) -> {
                if (config.autoWarp) {
                    performWarp()
                }
            }
        }
    }

    private fun handleWatcherAsMiniBoss(dialogue: String) {
        when {
            matchesAny(dialogue, watcherIntroLines) || matchesAny(dialogue, watcherSummonLines) -> {
                if (config.warnWatcherStart) {
                    sendPhaseWarning("Watcher mini-boss active!")
                }
            }
            dialogue.contains(WATCHER_STOP_LINE) || dialogue.contains(WATCHER_WIN_LINE) -> {
                sentPhaseWarnings.remove("Watcher mini-boss active!")
            }
        }
    }

    private fun handleFloorDialogue(floor: DungeonFloor, dialogue: String) {
        when (floor) {
            DungeonFloor.F1 -> handleBonzo(dialogue)
            DungeonFloor.F2 -> handleScarf(dialogue)
            DungeonFloor.F3 -> handleProfessor(dialogue)
            DungeonFloor.F4 -> handleThorn(dialogue)
            DungeonFloor.F5 -> handleLivid(dialogue)
            DungeonFloor.F6 -> handleSadan(dialogue)
            DungeonFloor.F7 -> handleNecron(dialogue)
            DungeonFloor.E -> {} // handled separately
        }
    }

    private fun handleBonzo(dialogue: String) {
        when {
            matchesAny(dialogue, bonzoIntroLines) -> {
                if (config.warnPhases) sendPhaseWarning("Bonzo fight started!")
            }
            matchesAny(dialogue, bonzoSecondPhaseLines) -> {
                if (config.warnPhases) sendPhaseWarning("Bonzo phase 2!")
            }
            dialogue.contains(BONZO_WARP_LINES) -> handleWarpLine()
        }
    }

    private fun handleScarf(dialogue: String) {
        when {
            matchesAny(dialogue, scarfIntroLines) -> {
                if (config.warnPhases) sendPhaseWarning("Scarf fight started!")
            }
            dialogue.contains(SCARF_WARP_LINE) -> handleWarpLine()
        }
    }

    private fun handleProfessor(dialogue: String) {
        when {
            matchesAny(dialogue, professorIntroLines) -> {
                if (config.warnPhases) sendPhaseWarning("Professor fight started!")
            }
            matchesAny(dialogue, professorPhase2Lines) -> {
                if (config.warnPhases) sendPhaseWarning("Professor phase 2!")
            }
            dialogue.contains(PROFESSOR_WARP_LINE) -> handleWarpLine()
        }
    }

    private fun handleThorn(dialogue: String) {
        when {
            matchesAny(dialogue, thornIntroLines) -> {
                if (config.warnPhases) sendPhaseWarning("Thorn fight started!")
            }
            dialogue.contains(THORN_WARP_LINE) -> handleWarpLine()
        }
    }

    private fun handleLivid(dialogue: String) {
        when {
            matchesAny(dialogue, lividWelcomeLines) -> {
                handleWarpLine()
            }
        }
    }

    private fun handleSadan(dialogue: String) {
        when {
            matchesAny(dialogue, sadanIntroLines) -> {
                if (config.warnPhases) sendPhaseWarning("Sadan fight started! Terracotta phase.")
            }
            matchesAny(dialogue, sadanPhase2Lines) -> {
                if (config.warnPhases) sendPhaseWarning("Sadan phase 2 - Giants!")
            }
            matchesAny(dialogue, sadanPhase3Lines) -> {
                if (config.warnPhases) sendPhaseWarning("Sadan phase 3 - Giant One!")
            }
            dialogue.contains(SADAN_WARP_LINE) -> handleWarpLine()
        }
    }

    private fun handleNecron(dialogue: String) {
        when {
            matchesAny(dialogue, necronIntroLines) -> {
                if (config.warnPhases) sendPhaseWarning("Necron fight started!")
            }
            dialogue.contains(NECRON_WARP_LINE) -> handleWarpLine()
        }
    }

    /**
     * Warps the party back to the hub when the boss speaks the last line of
     * its final phase. The remaining after-kill dialogue plays after the
     * dungeon already ended and never triggers a warp.
     */
    private fun handleWarpLine() {
        if (!config.autoWarp || finalPhaseWarped) return

        finalPhaseWarped = true
        performWarp()
    }

    /**
     * The dungeon (re)starts with the Mort map line, so all fight state is
     * reset for the new run.
     */
    @HandleEvent
    private fun onDungeonStart(event: DungeonStartEvent) {
        resetAllState()
    }

    @HandleEvent
    private fun onWorldChange() {
        resetAllState()
    }

    @HandleEvent
    private fun onDungeonEnd(event: DungeonCompleteEvent) {
        resetAllState()
    }
}
