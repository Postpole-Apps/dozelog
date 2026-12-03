package com.postpole.dozelog.data.db

import androidx.room.TypeConverter
import java.time.LocalDate

/** Enums are stored by `name`, [LocalDate] as ISO `yyyy-MM-dd`. Unknown names read back as null. */
class Converters {
    @TypeConverter fun localDateToString(value: LocalDate?): String? = value?.toString()
    @TypeConverter fun stringToLocalDate(value: String?): LocalDate? = value?.let(LocalDate::parse)

    @TypeConverter fun entryTypeToString(value: EntryType?): String? = value?.name
    @TypeConverter fun stringToEntryType(value: String?): EntryType? = value?.let { named<EntryType>(it) }

    @TypeConverter fun bottleContentToString(value: BottleContent?): String? = value?.name
    @TypeConverter fun stringToBottleContent(value: String?): BottleContent? = value?.let { named<BottleContent>(it) }

    @TypeConverter fun pumpModeToString(value: PumpMode?): String? = value?.name
    @TypeConverter fun stringToPumpMode(value: String?): PumpMode? = value?.let { named<PumpMode>(it) }

    @TypeConverter fun diaperKindToString(value: DiaperKind?): String? = value?.name
    @TypeConverter fun stringToDiaperKind(value: String?): DiaperKind? = value?.let { named<DiaperKind>(it) }

    @TypeConverter fun sleepPlaceToString(value: SleepPlace?): String? = value?.name
    @TypeConverter fun stringToSleepPlace(value: String?): SleepPlace? = value?.let { named<SleepPlace>(it) }

    @TypeConverter fun sideToString(value: Side?): String? = value?.name
    @TypeConverter fun stringToSide(value: String?): Side? = value?.let { named<Side>(it) }

    private inline fun <reified E : Enum<E>> named(name: String): E? = enumValues<E>().firstOrNull { it.name == name }
}
