package com.omersusin.geckorium.pc

import com.omersusin.geckorium.core.StepState
import com.omersusin.geckorium.core.capability.TransferCategory
import java.util.Locale
import java.util.Properties

/**
 * All sentences for people, English and Turkish. Files:
 * resources/geckorium/pc_en.properties and pc_tr.properties. TextsTest checks that
 * both have the same keys and the same number of {0} places.
 */
class Texts(val language: String) {

    private val rows = load(language)

    operator fun get(key: String, vararg args: Any): String {
        var text = rows.getProperty(key) ?: return key
        args.forEachIndexed { i, arg -> text = text.replace("{$i}", arg.toString()) }
        return text
    }

    fun category(category: TransferCategory): String = get("category.${category.name}")
    fun state(state: StepState): String = get("state.${state.name}")
    fun notice(notice: Notice): String = get("notice.${notice.id.name}", *notice.args)
    fun stopped(stopped: PcStopped): String = get("stopped.${stopped.reason.name}", stopped.browser)

    companion object {
        val LANGUAGES = listOf("en", "tr")

        fun forSystem(): Texts = Texts(Locale.getDefault().language.takeIf { it in LANGUAGES } ?: "en")

        internal fun load(language: String) = Properties().apply {
            Texts::class.java.getResourceAsStream("/geckorium/pc_$language.properties")!!.reader(Charsets.UTF_8).use(::load)
        }
    }
}
