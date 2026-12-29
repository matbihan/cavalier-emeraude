# Pont JNI de Stockfish : les fonctions natives sont liées par leur nom (Java_fr_..._NativeBridge_start),
# la classe et ses méthodes natives ne doivent donc être ni renommées ni retirées.
-keep class fr.matthieu_lebihan.echecs.engine.NativeBridge { *; }
