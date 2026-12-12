package be.noulez.body.data.db

import androidx.room.TypeConverter
import java.time.LocalDate

/** Dates stockées en nombre de jours depuis l'époque (tri et comparaisons SQL simples). */
class Converters {
    @TypeConverter
    fun localDateToEpochDay(date: LocalDate?): Long? = date?.toEpochDay()

    @TypeConverter
    fun epochDayToLocalDate(value: Long?): LocalDate? = value?.let(LocalDate::ofEpochDay)
}
