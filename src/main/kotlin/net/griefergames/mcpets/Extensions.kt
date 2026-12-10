package net.griefergames.mcpets

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import fr.nocsy.mcpets.MCPets
import fr.nocsy.mcpets.data.Pet
import net.griefergames.singularity.i18n.I18nService
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.text.i18n
import net.kyori.adventure.text.`object`.ObjectContents
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.Bukkit
import java.util.Locale

private const val DEFAULT_LOCALE_KEY = "de"
private const val BUNDLED_LOCALE_RESOURCE = "data/mcpets/locales/de.json"

private val LEGACY_SUMMON_HINT_REGEX = Regex(
    """^(?:(?:left|right)[\s-]*)?(?:click\s+to\s+)?summon(?:\s+pet)?[.!]*$""",
    RegexOption.IGNORE_CASE
)

private val bundledGermanLocale: Map<String, String> by lazy {
    loadBundledLocale(BUNDLED_LOCALE_RESOURCE)
}

private data class ResolvedI18n(
    val text: String,
    val fromService: Boolean
)

fun petSpriteObject(): Component {
    return Component.`object`(
        ObjectContents.sprite(
            Key.key("minecraft:gui"),
            Key.key("griefergames", "icons/pet_paw")
        )
    )
}

internal fun getI18nService(): I18nService? {
    return runCatching {
        Bukkit.getServer()?.servicesManager
            ?.getRegistration(I18nService::class.java)
            ?.provider
    }.getOrNull()
}

internal fun hasI18nTranslation(key: String, locale: Locale? = null): Boolean {
    return resolveI18n(key, locale) != null
}

private fun resolveI18n(key: String, locale: Locale? = null): ResolvedI18n? {
    val service = getI18nService()
    if (service != null) {
        val candidateLocales = buildList<String?> {
            locale?.toLanguageTag()?.let { add(it) }
            add(DEFAULT_LOCALE_KEY)
            add(null)
        }.distinct()
        for (localeKey in candidateLocales) {
            val format = runCatching { service.getOrNull(localeKey, key) }.getOrNull()
            if (format != null) {
                val text = runCatching { service.get(localeKey, key, emptyArray()) }.getOrNull()
                    ?: format.toPattern()
                return ResolvedI18n(text = text, fromService = true)
            }
        }
    }

    val bundled = bundledGermanLocale[key.lowercase()] ?: return null
    return ResolvedI18n(text = bundled, fromService = false)
}

private fun loadBundledLocale(resourcePath: String): Map<String, String> {
    return runCatching {
        val stream = MCPets::class.java.classLoader.getResourceAsStream(resourcePath) ?: return emptyMap()
        stream.bufferedReader(Charsets.UTF_8).use { reader ->
            val root = JsonParser.parseReader(reader).asJsonObject
            val entries = root.getAsJsonObject("breakdown:locale")?.getAsJsonObject("entries")
                ?: return emptyMap()
            val flattened = mutableMapOf<String, String>()
            fun flatten(prefix: String, element: JsonElement) {
                when {
                    element.isJsonObject -> {
                        for ((childKey, childValue) in element.asJsonObject.entrySet()) {
                            val nextKey = if (prefix.isEmpty()) childKey else "$prefix.$childKey"
                            flatten(nextKey, childValue)
                        }
                    }
                    element.isJsonArray -> {
                        flattened[prefix.lowercase()] = element.asJsonArray.joinToString("\n") { it.asString }
                    }
                    element.isJsonPrimitive -> {
                        flattened[prefix.lowercase()] = element.asString
                    }
                }
            }
            flatten("", entries)
            flattened
        }
    }.getOrDefault(emptyMap())
}

private fun deserializeLoreLine(line: String): Component {
    return LegacyComponentSerializer.legacySection()
        .deserialize(line)
        .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)
}

private fun isLegacySummonHint(line: Component): Boolean {
    val plain = PlainTextComponentSerializer.plainText().serialize(line).trim()
    return LEGACY_SUMMON_HINT_REGEX.matches(plain)
}

fun Pet.displayName(withSprite: Boolean = false, locale: Locale? = null): Component {
    val key = "mcpets.pet.${this.id.lowercase()}.name"
    val resolved = resolveI18n(key, locale)
    val name = when {
        resolved == null -> this.icon?.itemMeta?.displayName() ?: Component.text(this.id)
        resolved.fromService -> i18n(key)
        else -> deserializeLoreLine(resolved.text)
    }
    if (withSprite) {
        return petSpriteObject().append(Component.text(" ").append(name))
    }
    return name
}

fun Pet.descriptionLore(upstreamLore: List<Component>? = null, locale: Locale? = null): List<Component> {
    val key = "mcpets.pet.${this.id.lowercase()}.description"
    val resolved = resolveI18n(key, locale)
    if (resolved != null) {
        return if (resolved.fromService && !resolved.text.contains('\n')) {
            listOf(i18n(key))
        } else {
            resolved.text.split('\n').map { deserializeLoreLine(it) }
        }
    }

    val fallbackLore = upstreamLore ?: this.icon?.itemMeta?.lore().orEmpty()
    return fallbackLore.filterNot { isLegacySummonHint(it) }
}