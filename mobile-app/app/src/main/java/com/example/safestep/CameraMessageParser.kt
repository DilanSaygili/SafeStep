package com.example.safestep

import org.json.JSONObject
import java.util.Locale

object CameraMessageParser {

    private val moneyPrefixPattern = Regex("(?:money|para|banknote)[_\\s-]*(\\d+)", RegexOption.IGNORE_CASE)
    private val moneySuffixPattern = Regex("(\\d+)\\s*(?:lira|tl|try)", RegexOption.IGNORE_CASE)
    private val moneyPatterns = listOf(moneyPrefixPattern, moneySuffixPattern)
    private val numberPattern = Regex("\\d+")
    private val validBanknotes = setOf(5, 10, 20, 50, 100, 200)

    fun buildDetectionSentence(langCode: String, obj: JSONObject): String {
        val labelKey = obj.optString("label_key")
            .ifBlank { obj.optString("label") }
            .ifBlank { obj.optString("class") }
            .ifBlank { obj.optString("class_name") }
        val labelTr = obj.optString("label_tr")
            .ifBlank { obj.optString("tr_label") }
            .ifBlank { obj.optString("turkish_label") }
        val distance = obj.optDouble("distance_m", Double.NaN)

        val moneyText = buildMoneySentenceFromText(langCode, "$labelKey $labelTr")
        if (moneyText.isNotBlank()) return moneyText

        return UiText.obstacleSentence(langCode, labelKey, labelTr, distance)
    }

    fun buildFallbackSentence(langCode: String, obj: JSONObject): String {
        val directText = firstNonBlank(
            obj,
            "ui_text",
            "speech",
            "tts",
            "warning",
            "message",
            "msg",
            "text",
            "display"
        )
        if (directText.isNotBlank() && !isGenericInfo(directText)) {
            val moneyText = buildMoneySentenceFromText(langCode, directText)
            return moneyText.ifBlank { directText }
        }

        val labelKey = firstNonBlank(
            obj,
            "label_key",
            "label",
            "class",
            "class_name",
            "object",
            "object_name",
            "detected",
            "name",
            "category"
        )
        val labelTr = firstNonBlank(obj, "label_tr", "tr_label", "turkish_label")
        val distance = firstValidDouble(obj, "distance_m", "distance", "meters", "metre", "meter")

        val moneyText = buildMoneySentenceFromText(langCode, "$labelKey $labelTr")
        if (moneyText.isNotBlank()) return moneyText

        val obstacleText = UiText.obstacleSentence(langCode, labelKey, labelTr, distance)
        if (obstacleText.isNotBlank()) return obstacleText

        return ""
    }

    fun buildMoneySentenceFromJson(langCode: String, obj: JSONObject): String {
        val raw = listOf(
            obj.optString("value"),
            obj.optString("value_text"),
            obj.optString("amount"),
            obj.optString("money"),
            obj.optString("banknote"),
            obj.optString("label_key"),
            obj.optString("label"),
            obj.optString("label_tr"),
            obj.optString("message"),
            obj.optString("ui_text")
        ).joinToString(" ")
        return buildMoneySentenceFromText(langCode, raw)
    }

    private fun buildMoneySentenceFromText(langCode: String, text: String): String {
        val lower = text.lowercase(Locale.ROOT)
        val hasMoneyWord = lower.contains("lira") ||
                lower.contains("tl") ||
                lower.contains("try") ||
                lower.contains("money") ||
                lower.contains("para") ||
                lower.contains("banknote")
        if (!hasMoneyWord) return ""

        val values = mutableListOf<Int>()
        for (pattern in moneyPatterns) {
            pattern.findAll(text).forEach { match ->
                match.groupValues.getOrNull(1)?.toIntOrNull()?.let { values += it }
            }
        }

        if (values.isEmpty()) {
            numberPattern.findAll(text).forEach { match ->
                match.value.toIntOrNull()?.takeIf { it in validBanknotes }?.let { values += it }
            }
        }

        if (values.isEmpty()) return ""
        val amount = "${values.sum()} lira"
        return if (values.size > 1) {
            if (langCode == "tr") "Toplam $amount" else "Total $amount"
        } else {
            amount
        }
    }

    private fun firstNonBlank(obj: JSONObject, vararg keys: String): String {
        for (key in keys) {
            val value = obj.optString(key, "").trim()
            if (value.isNotBlank() && value.lowercase(Locale.ROOT) != "null") return value
        }
        return ""
    }

    private fun firstValidDouble(obj: JSONObject, vararg keys: String): Double {
        for (key in keys) {
            if (obj.has(key)) {
                val value = obj.optDouble(key, Double.NaN)
                if (!value.isNaN()) return value
            }
        }
        return Double.NaN
    }

    private fun isGenericInfo(text: String): Boolean {
        val clean = text.lowercase(Locale.ROOT).trim().removeSuffix(".")
        return clean == "ok" ||
                clean == "pong" ||
                clean == "ping" ||
                clean == "information received" ||
                clean == "bilgi alındı"
    }
}
