package dev.drainguard.data

/** Renders the user-controlled alert templates without exposing Android framework types. */
object NotificationText {
    fun render(template: String, slot: String, value: String, threshold: String): String =
        mapOf("{slot}" to slot, "{value}" to value, "{threshold}" to threshold)
            .entries
            .fold(template) { text, (token, replacement) -> text.replace(token, replacement) }
            .take(MAX_LENGTH)

    const val MAX_LENGTH = 120
}
