package com.example.safestep

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.graphics.Color
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.accessibility.AccessibilityManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ListView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.Locale
import java.util.UUID

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var tvTitle: TextView
    private lateinit var tvSubtitle: TextView
    private lateinit var tvHint: TextView
    private lateinit var tvConnStatus: TextView
    private lateinit var tvPowerStatus: TextView
    private lateinit var tvUsageTime: TextView
    private lateinit var tvLastMsg: TextView
    private lateinit var tvSectionConnection: TextView
    private lateinit var tvSectionVoice: TextView
    private lateinit var tvSectionLanguage: TextView
    private lateinit var tvSectionTalkBack: TextView
    private lateinit var tvSectionLastMsg: TextView
    private lateinit var tvLabelVolume: TextView
    private lateinit var tvLabelRate: TextView

    private lateinit var btnConnect: Button
    private lateinit var btnDisconnect: Button
    private lateinit var btnPower: Button
    private lateinit var btnLangTr: Button
    private lateinit var btnLangEn: Button
    private lateinit var btnTalkBackOn: Button
    private lateinit var btnTalkBackOff: Button
    private lateinit var btnVolMinus: Button
    private lateinit var btnVolPlus: Button
    private lateinit var tvVolValue: TextView
    private lateinit var btnRateMinus: Button
    private lateinit var btnRatePlus: Button
    private lateinit var tvRateValue: TextView
    private lateinit var btnSettings: Button

    private var tts: TextToSpeech? = null
    private var audioManager: AudioManager? = null
    private var accessibilityManager: AccessibilityManager? = null

    private var btAdapter: BluetoothAdapter? = null
    private var selectedDevice: BluetoothDevice? = null
    private var socket: BluetoothSocket? = null
    private var out: OutputStream? = null
    private var reader: BufferedReader? = null
    private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    private var isConnected = false
    private var isPoweredOn = false
    private var safeModeActive = false
    private var langCode = "tr"
    private var talkBackMode = false
    private var volumePercent = 80
    private var speechRate = 1.0f
    private var lastCameraSpeechAt = 0L
    private var lastUiMessageContent = "—"
    private val cameraSpeechTimeoutMs = 3000L

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var usageTimer: UsageTimer

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.parseColor("#020B18")
        window.navigationBarColor = Color.parseColor("#020B18")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            window.decorView.systemUiVisibility = 0
        }
        setContentView(R.layout.activity_main)

        bindViews()
        usageTimer = UsageTimer { elapsed ->
            tvUsageTime.text = t("Kullanım Süresi: $elapsed", "Usage Time: $elapsed")
            tvUsageTime.contentDescription = tvUsageTime.text
        }

        tts = TextToSpeech(this, this)
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        accessibilityManager = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
        btAdapter = BluetoothAdapter.getDefaultAdapter()
        talkBackMode = getSharedPreferences("safestep_prefs", Context.MODE_PRIVATE).getBoolean("talkback_mode", false)
        requestBtPermissionsIfNeeded()

        renderVoiceValues()
        clearButtonTints()
        applyVoiceToTts()
        applyVoiceToSystem()
        setupInteractions()
        updateUI()
    }

    private fun bindViews() {
        tvTitle = findViewById(R.id.tvTitle)
        tvSubtitle = findViewById(R.id.tvSubtitle)
        tvHint = findViewById(R.id.tvHint)
        tvConnStatus = findViewById(R.id.tvConnStatus)
        tvPowerStatus = findViewById(R.id.tvPowerStatus)
        tvUsageTime = findViewById(R.id.tvUsageTime)
        tvLastMsg = findViewById(R.id.tvLastMsg)
        tvSectionConnection = findViewById(R.id.tvSectionConnection)
        tvSectionVoice = findViewById(R.id.tvSectionVoice)
        tvSectionLanguage = findViewById(R.id.tvSectionLanguage)
        tvSectionTalkBack = findViewById(R.id.tvSectionTalkBack)
        tvSectionLastMsg = findViewById(R.id.tvSectionLastMsg)
        tvLabelVolume = findViewById(R.id.tvLabelVolume)
        tvLabelRate = findViewById(R.id.tvLabelRate)
        btnConnect = findViewById(R.id.btnConnect)
        btnDisconnect = findViewById(R.id.btnDisconnect)
        btnPower = findViewById(R.id.btnPower)
        btnLangTr = findViewById(R.id.btnLangTr)
        btnLangEn = findViewById(R.id.btnLangEn)
        btnTalkBackOn = findViewById(R.id.btnTalkBackOn)
        btnTalkBackOff = findViewById(R.id.btnTalkBackOff)
        btnVolMinus = findViewById(R.id.btnVolMinus)
        btnVolPlus = findViewById(R.id.btnVolPlus)
        tvVolValue = findViewById(R.id.tvVolValue)
        btnRateMinus = findViewById(R.id.btnRateMinus)
        btnRatePlus = findViewById(R.id.btnRatePlus)
        tvRateValue = findViewById(R.id.tvRateValue)
        btnSettings = findViewById(R.id.btnSettings)
    }

    private fun setupInteractions() {
        setupReadableText(tvTitle) { UiText.appNameForSpeech(langCode) }
        setupReadableText(tvSubtitle) { t("Akıllı gözlük kontrol merkezi", "Smart glasses control center") }
        setupReadableText(tvHint) { UiText.startupHint(langCode) }
        setupReadableText(tvConnStatus) { tvConnStatus.text.toString() }
        setupReadableText(tvPowerStatus) { tvPowerStatus.text.toString() }
        setupReadableText(tvUsageTime) { tvUsageTime.text.toString() }
        setupReadableText(tvSectionConnection) { tvSectionConnection.text.toString() }
        setupReadableText(tvSectionVoice) { tvSectionVoice.text.toString() }
        setupReadableText(tvSectionLanguage) { tvSectionLanguage.text.toString() }
        setupReadableText(tvSectionTalkBack) { tvSectionTalkBack.text.toString() }
        setupReadableText(tvSectionLastMsg) { tvSectionLastMsg.text.toString() }
        setupReadableText(tvLabelVolume) { tvLabelVolume.text.toString() }
        setupReadableText(tvLabelRate) { tvLabelRate.text.toString() }
        setupReadableText(tvVolValue) { tvVolValue.text.toString() }
        setupReadableText(tvRateValue) { tvRateValue.text.toString() }
        setupReadableText(tvLastMsg) { tvLastMsg.text.toString() }

        setupSpeakAndDoButton(btnSettings, { t("Bilgilendirme.", "Information.") }) { showSettingsInfo() }
        setupSpeakAndDoButton(btnConnect, { t("Cihaz seç, bağlan.", "Choose device, connect.") }) { onConnectDouble() }
        setupSpeakAndDoButton(btnDisconnect, { t("Bağlantıyı kes.", "Disconnect.") }) { onDisconnectDouble() }
        setupSpeakAndDoButton(btnPower, { powerButtonSpeechText() }) { onPowerDouble() }

        setupSpeakAndDoButton(btnLangTr, { t("Türkçe.", "Turkish language.") }) {
            langCode = "tr"
            applyLanguage()
            updateUI()
            speak("Türkçe seçildi.")
            sendSet()
        }

        setupSpeakAndDoButton(btnLangEn, { t("İngilizce.", "English language.") }) {
            langCode = "en"
            applyLanguage()
            updateUI()
            speak("English selected.")
            sendSet()
        }

        setupSpeakAndDoButton(btnTalkBackOn, { t("TalkBack modunu aç.", "Turn on TalkBack mode.") }) {
            talkBackMode = true
            getSharedPreferences("safestep_prefs", Context.MODE_PRIVATE).edit().putBoolean("talkback_mode", true).apply()
            updateUI()
            speak(t("TalkBack aktif.", "TalkBack active."))
        }

        setupSpeakAndDoButton(btnTalkBackOff, { t("TalkBack modunu kapat.", "Turn off TalkBack mode.") }) {
            talkBackMode = false
            getSharedPreferences("safestep_prefs", Context.MODE_PRIVATE).edit().putBoolean("talkback_mode", false).apply()
            updateUI()
            speak(t("TalkBack devre dışı.", "TalkBack off."))
        }

        setupSpeakAndDoButton(btnVolMinus, { t("Ses seviyesi azalt.", "Decrease volume.") }) {
            volumePercent = (volumePercent - 10).coerceAtLeast(0)
            applyVoiceToSystem()
            renderVoiceValues()
            speak(t("Ses yüzde $volumePercent", "Volume $volumePercent percent"))
            sendSet()
        }

        setupSpeakAndDoButton(btnVolPlus, { t("Ses seviyesi artır.", "Increase volume.") }) {
            volumePercent = (volumePercent + 10).coerceAtMost(100)
            applyVoiceToSystem()
            renderVoiceValues()
            speak(t("Ses yüzde $volumePercent", "Volume $volumePercent percent"))
            sendSet()
        }

        setupSpeakAndDoButton(btnRateMinus, { t("Konuşma hızını azalt.", "Decrease speech rate.") }) {
            speechRate = (speechRate - 0.1f).coerceAtLeast(0.5f)
            applyVoiceToTts()
            renderVoiceValues()
            speak(t("Hız ${"%.2f".format(speechRate)}", "Rate ${"%.2f".format(speechRate)}"))
            sendSet()
        }

        setupSpeakAndDoButton(btnRatePlus, { t("Konuşma hızını artır.", "Increase speech rate.") }) {
            speechRate = (speechRate + 0.1f).coerceAtMost(1.5f)
            applyVoiceToTts()
            renderVoiceValues()
            speak(t("Hız ${"%.2f".format(speechRate)}", "Rate ${"%.2f".format(speechRate)}"))
            sendSet()
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            applyLanguage()
            tts?.setSpeechRate(speechRate)
            val prefs = getSharedPreferences("safestep_prefs", Context.MODE_PRIVATE)
            if (!prefs.getBoolean("startup_hint_spoken", false)) {
                handler.postDelayed({ speak(UiText.startupHint(langCode)) }, 700L)
                prefs.edit().putBoolean("startup_hint_spoken", true).apply()
            }
        }
    }

    private fun currentSpeechLocale(): Locale {
        return if (langCode == "tr") Locale("tr", "TR") else Locale.US
    }

    private fun applyLanguage() {
        val locale = currentSpeechLocale()
        val engine = tts ?: return
        val result = engine.setLanguage(locale)

        if (result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED) {
            val bestVoice = engine.voices?.firstOrNull {
                it.locale.language.equals(locale.language, ignoreCase = true) &&
                    it.locale.country.equals(locale.country, ignoreCase = true) &&
                    !it.isNetworkConnectionRequired
            } ?: engine.voices?.firstOrNull {
                it.locale.language.equals(locale.language, ignoreCase = true) &&
                    it.locale.country.equals(locale.country, ignoreCase = true)
            } ?: engine.voices?.firstOrNull {
                it.locale.language.equals(locale.language, ignoreCase = true)
            }
            bestVoice?.let { engine.voice = it }
        }

        engine.setSpeechRate(speechRate)
        applyTextLocales(locale)
    }

    private fun applyTextLocales(locale: Locale) {
        if (!::tvTitle.isInitialized) return
        val views = listOf<TextView>(
            tvTitle, tvSubtitle, tvHint, tvConnStatus, tvPowerStatus, tvUsageTime,
            tvLastMsg, tvSectionConnection, tvSectionVoice, tvSectionLanguage,
            tvSectionTalkBack, tvSectionLastMsg, tvLabelVolume, tvLabelRate,
            btnConnect, btnDisconnect, btnPower, btnLangTr, btnLangEn,
            btnTalkBackOn, btnTalkBackOff, btnVolMinus, btnVolPlus,
            tvVolValue, btnRateMinus, btnRatePlus, tvRateValue, btnSettings
        )
        views.forEach { it.textLocale = locale }
    }

    private fun speak(text: String) {
        if (text.isBlank()) return

        applyVoiceToTts()
        tts?.speak(
            text,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "safestep_${System.currentTimeMillis()}"
        )
    }

    private fun glassesPowerStateMessage(poweredOn: Boolean): String {
        return t(
            if (poweredOn) "Gözlük açıldı" else "Gözlük kapatıldı",
            if (poweredOn) "Glasses on" else "Glasses off"
        )
    }

    private fun normalizeStatusMessage(message: String): String {
        val clean = message.trim()
        if (clean.isBlank()) return ""

        val normalized = clean.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        val powerOnPatterns = listOf(
            Regex("\\byolo\\b.*\\b(started|start|açıldı|acildi|on)\\b"),
            Regex("\\b(started|start)\\b.*\\(venv\\)")
        )
        val powerOffPatterns = listOf(
            Regex("\\byolo\\b.*\\b(stopped|stop|kapatıldı|kapatildi|off|closed)\\b"),
            Regex("\\b(stopped|stop)\\b.*\\(venv\\)")
        )
        val suppressedPatterns = listOf(
            Regex("\\byolo\\b.*\\bnot running\\b"),
            Regex("\\bnot running\\b.*\\byolo\\b")
        )

        return when {
            powerOnPatterns.any { it.containsMatchIn(normalized) } -> glassesPowerStateMessage(true)
            powerOffPatterns.any { it.containsMatchIn(normalized) } -> glassesPowerStateMessage(false)
            suppressedPatterns.any { it.containsMatchIn(normalized) } -> ""
            else -> clean
        }
    }

    private fun t(tr: String, en: String) = UiText.choose(langCode, tr, en)

    private fun shouldUseTalkBackCompatibleMode(): Boolean {
        val manager = accessibilityManager
        val systemTalkBackLooksOn = manager != null &&
            manager.isTouchExplorationEnabled &&
            manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_SPOKEN).isNotEmpty()
        return talkBackMode || systemTalkBackLooksOn
    }

    private fun setupReadableText(view: TextView, textProvider: () -> String) {
        AccessibleTapHelper.setupReadableText(
            view = view,
            textProvider = textProvider,
            shouldUseTalkBackCompatibleMode = ::shouldUseTalkBackCompatibleMode,
            speak = ::speak
        )
    }

    private fun setupSpeakAndDoButton(button: Button, hintProvider: () -> String, onAction: () -> Unit) {
        AccessibleTapHelper.setupSpeakAndDoButton(
            button = button,
            hintProvider = hintProvider,
            handler = handler,
            shouldUseTalkBackCompatibleMode = ::shouldUseTalkBackCompatibleMode,
            speak = ::speak,
            onAction = onAction
        )
    }

    private fun clearButtonTints() {
        val buttons = listOf(btnConnect, btnDisconnect, btnPower, btnLangTr, btnLangEn, btnTalkBackOn, btnTalkBackOff, btnVolMinus, btnVolPlus, btnRateMinus, btnRatePlus, btnSettings)
        buttons.forEach { button ->
            button.backgroundTintList = null
            button.isAllCaps = false
        }
    }

    private fun requestBtPermissionsIfNeeded() {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms += Manifest.permission.BLUETOOTH_CONNECT
            perms += Manifest.permission.BLUETOOTH_SCAN
        } else {
            perms += Manifest.permission.ACCESS_FINE_LOCATION
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    private fun onConnectDouble() {
        if (btAdapter == null) {
            speak(t("Bluetooth desteklenmiyor.", "Bluetooth not supported."))
            return
        }
        if (btAdapter?.isEnabled != true) {
            speak(t("Önce bluetoothu aç.", "Turn on Bluetooth first."))
            return
        }
        speak(t("Cihaz seçme ekranı.", "Device selection screen."))
        showBondedDevicePicker()
    }

    private fun onDisconnectDouble() {
        if (!isConnected) {
            speak(t("Zaten bağlı değilsin.", "You are already not connected."))
            return
        }
        closeConnection()
        isConnected = false
        isPoweredOn = false
        safeModeActive = false
        usageTimer.reset()
        updateUI()
        speak(t("Bağlantı kesildi.", "Connection disconnected."))
    }

    private fun onPowerDouble() {
        if (!isConnected) {
            speak(t("Önce gözlüğe bağlan.", "Connect to the glasses first."))
            return
        }
        isPoweredOn = !isPoweredOn
        val powerMessage = glassesPowerStateMessage(isPoweredOn)
        if (isPoweredOn) {
            usageTimer.start()
            setLastMessageText(powerMessage)
            speak(powerMessage)
            sendCmd("START")
        } else {
            usageTimer.stop()
            setLastMessageText(powerMessage)
            speak(powerMessage)
            sendCmd("STOP")
        }
        updateUI()
    }

    @SuppressLint("MissingPermission")
    private fun showBondedDevicePicker() {
        val visibleDevices = BluetoothDeviceFormatter.visiblePairedDevices(btAdapter?.bondedDevices.orEmpty())
        if (visibleDevices.isEmpty()) {
            speak(t("İsimli eşleştirilmiş cihaz yok. Telefonun Bluetooth ayarlarından cihazı eşleştir.", "No named paired devices. Pair the device in phone Bluetooth settings."))
            return
        }
        val labels = visibleDevices.map { BluetoothDeviceFormatter.label(it) }

        if (shouldUseTalkBackCompatibleMode()) {
            AlertDialog.Builder(this)
                .setTitle(t("Cihaz Seç", "Choose Device"))
                .setItems(labels.toTypedArray()) { _, which ->
                    selectedDevice = visibleDevices[which]
                    connectToDevice(visibleDevices[which])
                }
                .show()
            return
        }

        val listView = ListView(this)
        listView.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
        listView.choiceMode = ListView.CHOICE_MODE_NONE

        val dialog = AlertDialog.Builder(this)
            .setTitle(t("Cihaz Seç", "Choose Device"))
            .setView(listView)
            .setNegativeButton(t("İptal", "Cancel"), null)
            .create()

        var lastTapTime = 0L
        var lastTapPosition = -1
        val doubleTapWindowMs = 450L

        listView.setOnItemClickListener { _, _, position, _ ->
            val now = System.currentTimeMillis()
            val deviceLabel = labels[position]
            if (position == lastTapPosition && now - lastTapTime <= doubleTapWindowMs) {
                lastTapTime = 0L
                lastTapPosition = -1
                selectedDevice = visibleDevices[position]
                dialog.dismiss()
                connectToDevice(visibleDevices[position])
            } else {
                lastTapTime = now
                lastTapPosition = position
                speak(deviceLabel)
            }
        }

        dialog.show()
    }

    @SuppressLint("MissingPermission")
    private fun connectToDevice(device: BluetoothDevice) {
        speak(t("Bağlanılıyor.", "Connecting."))
        setLastMessageText("—")
        Thread {
            try {
                closeConnection()
                val s = try {
                    val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                    m.invoke(device, 1) as BluetoothSocket
                } catch (_: Exception) {
                    device.createRfcommSocketToServiceRecord(sppUuid)
                }
                btAdapter?.cancelDiscovery()
                s.connect()

                socket = s
                out = s.outputStream
                reader = BufferedReader(InputStreamReader(s.inputStream, Charsets.UTF_8))

                isConnected = true
                isPoweredOn = false
                safeModeActive = false
                runOnUiThread { updateUI() }
                runOnUiThread { speak(t("Bağlantı kuruldu.", "Connected.")) }
                sendSet()
                sendCmd("PING")
                readLoop()
            } catch (_: Exception) {
                isConnected = false
                isPoweredOn = false
                safeModeActive = false
                runOnUiThread { updateUI() }
                runOnUiThread { speak(t("Bağlantı başarısız.", "Connection failed.")) }
                closeConnection()
            }
        }.start()
    }

    private fun readLoop() {
        try {
            while (true) {
                val line = reader?.readLine() ?: break
                handleIncoming(line)
            }
        } catch (_: Exception) {
        } finally {
            isConnected = false
            isPoweredOn = false
            safeModeActive = false
            usageTimer.reset()
            runOnUiThread { updateUI() }
            runOnUiThread { speak(t("Bağlantı koptu.", "No connection.")) }
            closeConnection()
        }
    }

    private fun setLastMessageText(message: String) {
        lastUiMessageContent = normalizeStatusMessage(message).ifBlank { "—" }
        tvLastMsg.text = t("Son Mesaj: $lastUiMessageContent", "Last Message: $lastUiMessageContent")
        tvLastMsg.contentDescription = lastUiMessageContent
    }

    private fun handleIncoming(line: String) {
        val obj = try { JSONObject(line) } catch (_: Exception) {
            val clean = line.trim()
            if (clean.isNotBlank()) {
                runOnUiThread {
                    setLastMessageText(clean)
                }
            }
            return
        }

        val type = obj.optString("type").lowercase(Locale.ROOT)

        val msg = when (type) {
            "detection", "obstacle" -> CameraMessageParser.buildDetectionSentence(langCode, obj)
            "money", "currency", "para" -> CameraMessageParser.buildMoneySentenceFromJson(langCode, obj)
            "safe_mode", "safe_corridor_status", "tactile_paving", "kabartma_yol", "sari_kabartma_yol" -> {
                handleSafeMode(obj)
                ""
            }
            else -> CameraMessageParser.buildFallbackSentence(langCode, obj)
        }

        val displayMessage = normalizeStatusMessage(msg)

        if (displayMessage.isNotBlank()) {
            runOnUiThread {
                setLastMessageText(displayMessage)
            }
            speakCameraMessage(displayMessage)
        }
    }

    private fun speakCameraMessage(msg: String) {
        val now = System.currentTimeMillis()
        if (now - lastCameraSpeechAt < cameraSpeechTimeoutMs) return
        lastCameraSpeechAt = now
        speak(msg)
    }

    private fun handleSafeMode(obj: JSONObject) {
        val active = readActiveState(obj) ?: return
        if (active == safeModeActive) return
        safeModeActive = active

        val message = t(
            if (active) "Güvenli koridor aktif." else "Güvenli koridor sonlandı.",
            if (active) "Safe corridor active." else "Safe corridor ended."
        )
        runOnUiThread {
            setLastMessageText(message)
            speak(message)
        }
    }

    private fun readActiveState(obj: JSONObject): Boolean? {
        if (obj.has("active")) return obj.optBoolean("active")
        if (obj.has("is_active")) return obj.optBoolean("is_active")

        val state = listOf("status_key", "status", "state", "mode")
            .firstNotNullOfOrNull { key -> obj.optString(key, "").takeIf { it.isNotBlank() } }
            ?.lowercase(Locale.ROOT)
            ?: return null

        return when (state) {
            "active", "on", "true", "1", "enabled" -> true
            "inactive", "off", "false", "0", "disabled", "ended", "end" -> false
            else -> null
        }
    }

    private fun sendCmd(cmd: String) {
        val msg = JSONObject().put("cmd", cmd).toString() + "\n"
        try {
            out?.write(msg.toByteArray(Charsets.UTF_8))
            out?.flush()
        } catch (_: Exception) {}
    }

    private fun sendSet() {
        if (!isConnected) return
        val obj = JSONObject()
            .put("cmd", "SET")
            .put("speech_rate", speechRate)
            .put("volume", (volumePercent / 100f).coerceIn(0.0f, 1.0f))
            .put("lang", langCode)
        try {
            out?.write((obj.toString() + "\n").toByteArray(Charsets.UTF_8))
            out?.flush()
        } catch (_: Exception) {}
    }

    private fun updateUI() {
        tvTitle.text = "SafeStep"
        tvSubtitle.text = t("Akıllı gözlük kontrol merkezi", "Smart glasses control center")
        tvHint.text = if (shouldUseTalkBackCompatibleMode()) {
            t(
                "TalkBack aktif: Uygulama telefon ayarlarınızla uyumlu çalışacaktır.",
                "TalkBack on: The app will align with your phone settings."
            )
        } else {
            t(
                "İpucu: Butona bir kez dokununca işlevi sesli okunur, çift dokununca işlem gerçekleştirilir.",
                "Hint: Tap a button once to hear its function, double tap to perform the action."
            )
        }
        tvConnStatus.text = t(
            if (isConnected) "Durum: Bağlı" else "Durum: Bağlı değil",
            if (isConnected) "Status: Connected" else "Status: Not connected"
        )
        tvPowerStatus.text = t(
            if (isPoweredOn) "Gözlük: Açık" else "Gözlük: Kapalı",
            if (isPoweredOn) "Glasses: On" else "Glasses: Off"
        )
        tvPowerStatus.setTextColor(Color.parseColor(if (isPoweredOn) "#38E27D" else "#FF5C66"))
        tvUsageTime.text = t("Kullanım Süresi: ${usageTimer.format()}", "Usage Time: ${usageTimer.format()}")
        setLastMessageText(lastUiMessageContent)

        tvSectionConnection.text = t("Bağlantı", "Connection")
        tvSectionVoice.text = t("Ses Ayarları", "Voice Settings")
        tvSectionLanguage.text = t("Dil", "Language")
        tvSectionTalkBack.text = t("TalkBack Modu", "TalkBack Mode")
        tvSectionLastMsg.text = t("Son Mesaj", "Last Message")
        tvLabelVolume.text = t("Ses Seviyesi", "Volume")
        tvLabelRate.text = t("Konuşma Hızı", "Speech Rate")
        btnConnect.text = t("Cihaz Seç/Bağlan", "Choose Device/Connect")
        btnDisconnect.text = t("Bağlantıyı Kes", "Disconnect")
        btnPower.text = t(if (isPoweredOn) "Gözlüğü Kapat" else "Gözlüğü Aç", if (isPoweredOn) "Turn Glasses Off" else "Turn Glasses On")
        btnSettings.text = "i"
        btnLangTr.text = "🇹🇷  Türkçe"
        btnLangEn.text = "🇬🇧  English"
        btnTalkBackOn.text = t("TalkBack Aktif", "TalkBack On")
        btnTalkBackOff.text = t("TalkBack Devre Dışı", "TalkBack Off")

        applyButtonBackground(btnConnect, if (isConnected) R.drawable.bg_btn_green else R.drawable.bg_btn_neutral)
        applyButtonBackground(btnDisconnect, if (isConnected) R.drawable.bg_btn_red else R.drawable.bg_btn_neutral)
        applyButtonBackground(btnPower, if (!isConnected) R.drawable.bg_btn_neutral else if (isPoweredOn) R.drawable.bg_btn_green else R.drawable.bg_btn_neutral)
        applyButtonBackground(btnLangTr, R.drawable.bg_btn_neutral)
        applyButtonBackground(btnLangEn, R.drawable.bg_btn_neutral)
        applyButtonBackground(btnTalkBackOn, if (talkBackMode) R.drawable.bg_btn_green else R.drawable.bg_btn_neutral)
        applyButtonBackground(btnTalkBackOff, if (!talkBackMode) R.drawable.bg_btn_green else R.drawable.bg_btn_neutral)
        applyButtonBackground(btnVolMinus, R.drawable.bg_btn_neutral)
        applyButtonBackground(btnVolPlus, R.drawable.bg_btn_neutral)
        applyButtonBackground(btnRateMinus, R.drawable.bg_btn_neutral)
        applyButtonBackground(btnRatePlus, R.drawable.bg_btn_neutral)
        applyButtonBackground(btnSettings, R.drawable.bg_btn_neutral)

        updateContentDescriptions()
    }

    private fun applyButtonBackground(button: Button, drawableRes: Int) {
        button.setBackgroundResource(drawableRes)
        button.backgroundTintList = null
        button.isAllCaps = false
    }

    private fun updateContentDescriptions() {
        val views = listOf(tvTitle, tvSubtitle, tvHint, tvConnStatus, tvPowerStatus, tvUsageTime, tvSectionConnection, tvSectionVoice, tvSectionLanguage, tvSectionTalkBack, tvSectionLastMsg, tvLabelVolume, tvLabelRate, tvVolValue, tvRateValue, tvLastMsg)
        views.forEach { it.contentDescription = it.text }
        btnConnect.contentDescription = t("Cihaz seç, bağlan.", "Choose device, connect.")
        btnDisconnect.contentDescription = t("Bağlantıyı kes.", "Disconnect.")
        btnPower.contentDescription = powerButtonSpeechText()
        btnLangTr.contentDescription = t("Türkçe dil seçeneği.", "Turkish language option.")
        btnLangEn.contentDescription = t("İngilizce dil seçeneği.", "English language option.")
        btnTalkBackOn.contentDescription = t("TalkBack aktif modu.", "TalkBack mode on.")
        btnTalkBackOff.contentDescription = t("TalkBack devre dışı modu.", "TalkBack mode off.")
        btnSettings.contentDescription = t("Bilgilendirme.", "Information.")
    }

    private fun showSettingsInfo() {
        val message = SettingsInfoText.message(langCode)

        val messageView = TextView(this).apply {
            text = message
            textSize = 16f
            setTextColor(Color.parseColor("#102033"))
            setPadding(48, 28, 48, 8)
            isClickable = true
            isFocusable = true
            contentDescription = message
            setOnClickListener {
                if (!shouldUseTalkBackCompatibleMode()) speak(message)
            }
        }

        AlertDialog.Builder(this)
            .setTitle(SettingsInfoText.title(langCode))
            .setView(messageView)
            .setPositiveButton(t("Tamam", "OK"), null)
            .show()
    }

    private fun powerButtonSpeechText(): String {
        return t(
            if (isPoweredOn) "Gözlüğü kapat." else "Gözlüğü aç.",
            if (isPoweredOn) "Turn glasses off." else "Turn glasses on."
        )
    }

    private fun closeConnection() {
        try { reader?.close() } catch (_: Exception) {}
        try { out?.close() } catch (_: Exception) {}
        try { socket?.close() } catch (_: Exception) {}
        reader = null
        out = null
        socket = null
    }

    private fun renderVoiceValues() {
        tvVolValue.text = "$volumePercent%"
        tvRateValue.text = "${"%.2f".format(speechRate)}x"
    }

    private fun applyVoiceToTts() { tts?.setSpeechRate(speechRate) }

    private fun applyVoiceToSystem() {
        val max = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: return
        val v = (volumePercent / 100f * max).toInt().coerceIn(0, max)
        audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
    }

    override fun onDestroy() {
        super.onDestroy()
        usageTimer.stop()
        closeConnection()
        tts?.shutdown()
    }
}
