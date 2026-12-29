# Règles R8 de l'application. Les bibliothèques (Compose, OkHttp, kotlinx.serialization, coroutines)
# apportent leurs propres règles ; le pont JNI de Stockfish a les siennes dans engine/consumer-rules.pro.

# Traces d'erreur lisibles après réduction (le fichier mapping.txt permet de les décoder).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Classes @Serializable de l'application (API, sauvegardes locales) : leurs sérialiseurs sont retrouvés
# par le compagnon généré. Règles recommandées par kotlinx.serialization, limitées à notre paquet.
-keepclassmembers @kotlinx.serialization.Serializable class fr.matthieu_lebihan.echecs.** {
    static ** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class fr.matthieu_lebihan.echecs.** {
    kotlinx.serialization.KSerializer serializer(...);
}
