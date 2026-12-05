package be.kauffmanhydro.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        StationEntite::class, StationZeroEntite::class, StationValeurEntite::class, AnomalieEntite::class,
        CollecteEntite::class, RegleZeroEntite::class, ZeroCorrectionEntite::class, CorrectionImpactEntite::class,
        MesureEntite::class, AssociationEntite::class, JournalEntite::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class BaseHydro : RoomDatabase() {
    abstract fun stations(): StationDao
    abstract fun valeurs(): ValeurDao
    abstract fun anomalies(): AnomalieDao
    abstract fun collectes(): CollecteDao
    abstract fun mesures(): MesureDao
    abstract fun journal(): JournalDao
    abstract fun sauvegarde(): SauvegardeDao

    companion object {
        const val NOM = "hydro-kauffman.db"

        fun ouvrir(context: Context): BaseHydro =
            Room.databaseBuilder(context.applicationContext, BaseHydro::class.java, NOM)
                .build()
    }
}
