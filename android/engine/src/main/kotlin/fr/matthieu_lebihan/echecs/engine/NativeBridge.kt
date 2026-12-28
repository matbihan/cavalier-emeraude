package fr.matthieu_lebihan.echecs.engine

/** Accès brut au moteur natif : lignes UCI en entrée et en sortie. */
internal object NativeBridge : UciTransport {
    init {
        System.loadLibrary("stockfishjni")
    }

    external override fun start()
    external override fun send(line: String)
    external override fun readLine(): String?
}
