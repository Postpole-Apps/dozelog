package com.postpole.dozelog.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate

// Every table is sync-ready: a UUID v7 `id` made by newId(), `updatedAt` written by the repository
// layer only, `deviceId` of the install that made the last write, and a soft-delete flag.
// Times are epoch ms UTC. Quantities are canonical ml, g and mm.

@Entity(tableName = "baby")
data class Baby(
    @PrimaryKey val id: String,
    val name: String,
    val birthDate: LocalDate?,
    val colorTag: Int,
    val archived: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    val deviceId: String,
    @ColumnInfo(defaultValue = "0") val deleted: Boolean = false,
)

@Entity(
    tableName = "log_entry",
    foreignKeys = [
        ForeignKey(
            entity = Baby::class,
            parentColumns = ["id"],
            childColumns = ["babyId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("babyId", "startAt"), Index("babyId", "type")],
)
data class LogEntry(
    @PrimaryKey val id: String,
    val babyId: String,
    val type: EntryType,
    val startAt: Long,
    /** null means a running timer. */
    val endAt: Long?,
    val zoneOffsetMin: Int,
    val bottleContent: BottleContent?,
    val amountMl: Double?,
    val pumpLeftMl: Double?,
    val pumpRightMl: Double?,
    val pumpMode: PumpMode?,
    val diaperKind: DiaperKind?,
    val sleepPlace: SleepPlace?,
    val solidsText: String?,
    val solidsAmount: Double?,
    val solidsUnit: String?,
    val note: String?,
    val pausedMs: Long = 0,
    val createdAt: Long,
    val updatedAt: Long,
    val deviceId: String,
    @ColumnInfo(defaultValue = "0") val deleted: Boolean = false,
)

@Entity(
    tableName = "breast_segment",
    foreignKeys = [
        ForeignKey(
            entity = LogEntry::class,
            parentColumns = ["id"],
            childColumns = ["entryId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("entryId")],
)
data class BreastSegment(
    @PrimaryKey val id: String,
    val entryId: String,
    val side: Side,
    val startAt: Long,
    val endAt: Long?,
    val createdAt: Long,
    val updatedAt: Long,
    val deviceId: String,
    @ColumnInfo(defaultValue = "0") val deleted: Boolean = false,
)

@Entity(
    tableName = "growth_entry",
    foreignKeys = [
        ForeignKey(
            entity = Baby::class,
            parentColumns = ["id"],
            childColumns = ["babyId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("babyId", "measuredAt")],
)
data class GrowthEntry(
    @PrimaryKey val id: String,
    val babyId: String,
    val measuredAt: Long,
    val weightG: Double?,
    val lengthMm: Double?,
    val headMm: Double?,
    val note: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val deviceId: String,
    @ColumnInfo(defaultValue = "0") val deleted: Boolean = false,
)

@Entity(tableName = "custom_type")
data class CustomType(
    @PrimaryKey val id: String,
    val name: String,
    val icon: String,
    val createdAt: Long,
    val updatedAt: Long,
    val deviceId: String,
    @ColumnInfo(defaultValue = "0") val deleted: Boolean = false,
)
