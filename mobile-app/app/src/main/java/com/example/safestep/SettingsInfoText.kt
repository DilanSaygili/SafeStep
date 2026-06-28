package com.example.safestep

object SettingsInfoText {

    fun title(langCode: String): String {
        return UiText.choose(langCode, "Bilgilendirme", "Information")
    }

    fun message(langCode: String): String {
        return UiText.choose(
            langCode,
            """Bu uygulama yalnızca SafeStep akıllı gözlük modeline bağlanmak için tasarlandı, farklı Bluetooth cihazlarına bağlanırken lütfen telefonunuzun kendi bağlantı sayfasını kullanın.

Gözlüğün güç desteği için kullanılan powerbank, sistemi yaklaşık 4-5 saat kesintisiz kullanmanıza olanak sağlar. Ne kadar süredir kullanmakta olduğunuzu ana ekrandan takip edebilirsiniz.

Telefonunuzda TalkBack kullanıyorsanız ana ekranın alt kısmındaki TalkBack aktif seçeneğini, kullanmıyorsanız yanındaki devre dışı seçeneğini seçmeniz tavsiye edilir.

Kamera görüş açısında hissedilebilir yüzey oldugunda gözlüğünüz otomatik olarak performans moduna geçerek güç tasarrufu sağlayacaktır.

Lütfen uygulamayı kullanırken Bluetooth'unuzun açık olduğundan emin olun.""".trimIndent(),
            """This application is designed only to connect with the SafeStep smart glasses. Please use your phone’s own Bluetooth settings when connecting to other devices.

The power bank used to supply the glasses allows approximately 4–5 hours of continuous usage. You can track how long you have been using the device from the main screen.

If you are using TalkBack on your phone, it is recommended to select the "TalkBack Active" option at the bottom of the main screen. If not, you can select the "TalkBack Disabled" option.

When a tactile paving surface is detected in the camera's field of view, your glasses will automatically switch to performance mode to save power.

Please make sure your Bluetooth is turned on while using the application.""".trimIndent()
        )
    }
}
