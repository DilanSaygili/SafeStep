package com.example.safestep

object UiText {
    fun choose(lang: String, tr: String, en: String): String = if (lang == "tr") tr else en

    fun appNameForSpeech(lang: String): String = if (lang == "tr") "Seyf Step" else "Safe Step"

    fun startupHint(lang: String): String = choose(
        lang,
        "${appNameForSpeech(lang)}e hoşgeldiniz. İpucu. Butona bir kez dokununca işlevi sesli okunur, çift dokununca işlem gerçekleştirilir.",
        "${appNameForSpeech(lang)} started. Hint. Tap a button once to hear its function. Double tap to perform the action."
    )

    fun obstacleSentence(lang: String, labelKey: String, labelTr: String, distance: Double): String {
        val hasDist = !distance.isNaN()
        return if (lang == "tr") {
            val base = when (labelKey.lowercase()) {
                "cukur", "pothole" -> "Dikkat çukur."
                "merdiven", "stairs", "stair" -> "Dikkat merdiven."
                "araba", "car" -> "Dikkat araba."
                "agac", "ağaç", "tree" -> "Dikkat ağaç."
                "insan", "person", "human" -> "Önünde insan var."
                "trafik_levhasi", "traffic_sign" -> "Trafik levhası."
                "kabartma_yol", "sari_kabartma_yol", "tactile_paving", "yellow_tactile_paving" -> "Güvenli koridor aktif."
                else -> if (labelTr.isNotBlank()) "Dikkat $labelTr." else ""
            }
            if (base.isBlank()) "" else if (hasDist) "$base Yaklaşık ${"%.1f".format(distance)} metre." else base
        } else {
            val base = when (labelKey.lowercase()) {
                "cukur", "pothole" -> "Caution. Pothole ahead."
                "merdiven", "stairs", "stair" -> "Caution. Stairs ahead."
                "araba", "car" -> "Caution. Car ahead."
                "agac", "ağaç", "tree" -> "Caution. Tree ahead."
                "insan", "person", "human" -> "Person ahead."
                "trafik_levhasi", "traffic_sign" -> "Traffic sign."
                "kabartma_yol", "sari_kabartma_yol", "tactile_paving", "yellow_tactile_paving" -> "Safe corridor active."
                else -> if (labelKey.isNotBlank()) "Obstacle: $labelKey." else ""
            }
            if (base.isBlank()) "" else if (hasDist) "$base Approximately ${"%.1f".format(distance)} meters." else base
        }
    }

    fun moneySentence(lang: String, labelKey: String, valueText: String): String {
        val raw = valueText.ifBlank { labelKey }
        val normalized = raw
            .replace("money_", "")
            .replace("para_", "")
            .replace("tl", "", ignoreCase = true)
            .replace("try", "", ignoreCase = true)
            .replace("_", " ")
            .trim()
        return if (normalized.isBlank()) "" else "$normalized lira"
    }
}
