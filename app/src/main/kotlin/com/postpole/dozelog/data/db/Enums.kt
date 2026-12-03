package com.postpole.dozelog.data.db

/** Stored by `name` (see [Converters]). Never rename or reorder-by-ordinal: the name is the stored value. */
enum class EntryType { BREAST, BOTTLE, PUMP, SLEEP, DIAPER, SOLIDS, NOTE }

enum class BottleContent { FORMULA, EXPRESSED, OTHER }

enum class PumpMode { LEFT, RIGHT, BOTH }

enum class DiaperKind { WET, DIRTY, MIXED, DRY }

enum class SleepPlace { CRIB, PRAM, CARRIER, BED, OTHER }

enum class Side { LEFT, RIGHT }
