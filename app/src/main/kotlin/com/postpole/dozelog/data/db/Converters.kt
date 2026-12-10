package com.postpole.dozelog.data.db

import androidx.room.TypeConverter
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** Enums are stored by `name`; [LocalDate] as ISO `yyyy-MM-dd`. Unknown names read as null. */
class Converters {
    @TypeConverter fun localDateToString(value: LocalDate?): String? = value?.toString()
    @TypeConverter fun stringToLocalDate(value: String?): LocalDate? = value?.let {
        try {
            LocalDate.parse(it)
        } catch (_: DateTimeParseException) {
            // Fixed message and no cause: the stored string must never reach a crash report.
            throw IllegalStateException("Stored date is not a valid ISO date")
        }
    }

    @TypeConverter fun entryTypeToString(value: EntryType?): String? = value?.name
    @TypeConverter fun stringToEntryType(value: String?): EntryType? = value?.let { enumOrNull<EntryType>(it) }

    @TypeConverter fun bottleContentToString(value: BottleContent?): String? = value?.name
    @TypeConverter fun stringToBottleContent(value: String?): BottleContent? = value?.let { enumOrNull<BottleContent>(it) }

    @TypeConverter fun pumpModeToString(value: PumpMode?): String? = value?.name
    @TypeConverter fun stringToPumpMode(value: String?): PumpMode? = value?.let { enumOrNull<PumpMode>(it) }

    @TypeConverter fun diaperKindToString(value: DiaperKind?): String? = value?.name
    @TypeConverter fun stringToDiaperKind(value: String?): DiaperKind? = value?.let { enumOrNull<DiaperKind>(it) }

    @TypeConverter fun sleepPlaceToString(value: SleepPlace?): String? = value?.name
    @TypeConverter fun stringToSleepPlace(value: String?): SleepPlace? = value?.let { enumOrNull<SleepPlace>(it) }

    @TypeConverter fun sideToString(value: Side?): String? = value?.name
    @TypeConverter fun stringToSide(value: String?): Side? = value?.let { enumOrNull<Side>(it) }

    private inline fun <reified E : Enum<E>> enumOrNull(name: String): E? =
        enumValues<E>().firstOrNull { it.name == name }
}
