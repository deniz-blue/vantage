package blue.deniz.vantage.app

interface BackgroundEventChecks {
    fun schedule()

    fun cancel()
}

fun interface BackgroundUploads {
    fun uploadWhenConnected()
}
