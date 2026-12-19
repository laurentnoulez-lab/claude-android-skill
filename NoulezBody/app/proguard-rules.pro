# --- NoulezBody : règles R8 ---------------------------------------------------------------
# Room, Hilt et Compose fournissent leurs propres règles consommateur (consumer rules).

# kotlinx.serialization : conserver les sérialiseurs générés des modèles d'export/import.
-keepattributes *Annotation*, InnerClasses, Signature, Exceptions
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class be.noulez.body.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class be.noulez.body.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class be.noulez.body.**$$serializer { *; }

# Room : entités et DAO (sécurité supplémentaire, les noms de colonnes sont dans le schéma).
-keep class be.noulez.body.data.db.entity.** { *; }

# Conserver les numéros de ligne pour des traces d'erreur lisibles.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Widgets Glance (1.6.1) : ne pas fusionner ni renommer les GlanceAppWidget. En 1.6.0, R8 avait
# fusionné TrainingWidget et StatsWidget en une seule classe ; or Glance identifie chaque widget
# par le nom de sa classe (GlanceAppWidgetManager.getGlanceIds, updateAll).
-keep class * extends androidx.glance.appwidget.GlanceAppWidget { <init>(); }
-keep class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver { <init>(); }
