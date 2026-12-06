package app.stagedeck.core.deck

import kotlinx.serialization.json.Json
import java.io.File

/** Stores the [DeckConfig] as pretty JSON; writes atomically so a crash can't corrupt it. */
class DeckRepository(private val file: File) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true; classDiscriminator = "type" }

    fun load(): DeckConfig = try {
        if (file.exists()) json.decodeFromString(DeckConfig.serializer(), file.readText()).takeIf { it.decks.isNotEmpty() } ?: DeckConfig.default()
        else DeckConfig.default()
    } catch (e: Exception) {
        // keep the unreadable file so the user's work isn't silently lost
        runCatching { file.copyTo(File(file.parentFile, file.name + ".bad"), overwrite = true) }
        DeckConfig.default()
    }

    fun encode(config: DeckConfig): String = json.encodeToString(DeckConfig.serializer(), config)

    /** Parses an exported config; null if it is not a valid, non-empty StageDeck config. */
    fun decode(text: String): DeckConfig? = try {
        json.decodeFromString(DeckConfig.serializer(), text).takeIf { it.decks.isNotEmpty() }
    } catch (e: Exception) {
        null
    }

    fun save(config: DeckConfig) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(DeckConfig.serializer(), config))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }
}
